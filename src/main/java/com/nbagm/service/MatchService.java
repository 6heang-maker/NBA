package com.nbagm.service;

import com.nbagm.engine.BasketballGameEngine;
import com.nbagm.entity.*;
import com.nbagm.repository.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class MatchService {
    private final SaveGameRepository saves;
    private final GamePlayerRepository players;
    private final TacticRepository tactics;
    private final GameMatchRepository matches;
    private final PlayerStatRepository stats;
    private final LineupService lineups;

    public MatchService(SaveGameRepository saves, GamePlayerRepository players,
                        TacticRepository tactics, GameMatchRepository matches,
                        PlayerStatRepository stats, LineupService lineups) {
        this.saves = saves; this.players = players; this.tactics = tactics;
        this.matches = matches; this.stats = stats; this.lineups = lineups;
    }

    @Transactional
    public MatchupView matchup(String key, UUID saveId, String opponent) {
        SaveGame save = locked(key, saveId);
        return matchup(save, opponent);
    }

    private MatchupView matchup(SaveGame save, String opponent) {
        UUID saveId = save.getId();
        validateOpponent(save, opponent);
        List<GamePlayer> home = roster(saveId, save.getTeamCode());
        List<GamePlayer> away = roster(saveId, opponent);
        if (!save.isFinished()) {
            lineups.ensureConfigured(save, save.getTeamCode(), home);
            lineups.ensureConfigured(save, opponent, away);
        }
        return new MatchupView(save.getTeamCode(), opponent,
                home.stream().map(GamePlayer::view).toList(), away.stream().map(GamePlayer::view).toList(),
                tacticView(tactic(saveId, save.getTeamCode())), tacticView(tactic(saveId, opponent)));
    }

    @Transactional
    public MatchupView updateLineup(String key, UUID saveId, LineupRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Lineup is required");
        SaveGame save = locked(key, saveId);
        GameService.requirePlaying(save);
        lineups.update(saveId, save.getTeamCode(), request.rotation());
        lineups.ensureConfigured(save, save.getTeamCode(), roster(saveId, save.getTeamCode()));
        return matchup(save, request.opponentTeamCode());
    }

    @Transactional
    public MatchupView autoLineup(String key, UUID saveId, AutoLineupRequest request) {
        SaveGame save = locked(key, saveId);
        GameService.requirePlaying(save);
        if (request == null || request.mode() == null || !List.of("ALL", "MINUTES").contains(request.mode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "자동 라인업 방식을 선택하세요.");
        }
        validateOpponent(save, request.opponentTeamCode());
        lineups.configureUser(save, roster(saveId, save.getTeamCode()), request.mode().equals("MINUTES"));
        return matchup(save, request.opponentTeamCode());
    }

    @Transactional(readOnly = true)
    public LineupNeeds lineupNeeds(String key, UUID saveId) {
        SaveGame save = owned(key, saveId);
        var roster = players.findBySaveIdAndTeamCodeOrderById(saveId, save.getTeamCode());
        return new LineupNeeds(LineupService.missingPositions(roster), Math.max(0, 10 - roster.size()));
    }

    @Transactional
    public TacticView updateTactic(String key, UUID saveId, TacticRequest request) {
        if (request == null || request.offenseStyle() == null || request.defenseStyle() == null
                || request.paceStyle() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "공격 전술, 수비 전술, 경기 속도를 모두 선택하세요.");
        }
        SaveGame save = locked(key, saveId);
        GameService.requirePlaying(save);
        List<GamePlayer> roster = roster(saveId, save.getTeamCode());
        lineups.ensureConfigured(save, save.getTeamCode(), roster);
        Long featuredId = request.offenseStyle() == OffenseStyle.FEATURED ? request.featuredPlayerId() : null;
        if (featuredId != null && roster.stream().noneMatch(player -> player.getId().equals(featuredId)
                && player.getRotationMinutes() > 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "핵심 선수는 출전 시간이 있는 내 구단 선수여야 합니다.");
        }
        if (request.offenseStyle() == OffenseStyle.FEATURED && featuredId == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "공격의 핵심 선수를 선택하세요.");
        }
        Tactic tactic = tactic(saveId, save.getTeamCode());
        tactic.update(request.offenseStyle(), request.defenseStyle(), request.paceStyle(), featuredId);
        return tacticView(tactic);
    }

    @Transactional
    public MatchView simulate(String key, UUID saveId, SimulateRequest request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Opponent is required");
        SaveGame save = locked(key, saveId);
        String home = save.getTeamCode();
        String away = request.opponentTeamCode();
        validateOpponent(save, away);
        java.time.LocalDate practiceDate = GameMatch.practiceDate(save.getSeasonEndYear());
        Optional<GameMatch> previous = matches.findBySaveIdAndGameDateAndHomeTeamCodeAndAwayTeamCodeAndMatchType(
                saveId, practiceDate, home, away, MatchType.PRACTICE);
        if (previous.isEmpty() && save.getSeasonEndYear() == 2019) {
            previous = matches.findFirstBySaveIdAndHomeTeamCodeAndAwayTeamCodeAndMatchTypeIsNullOrderByGameDateAsc(
                    saveId, home, away);
        }
        if (previous.isPresent()) return view(previous.get());
        GameService.requirePlaying(save);
        List<GamePlayer> homeRoster = roster(saveId, home);
        List<GamePlayer> awayRoster = roster(saveId, away);
        lineups.ensureConfigured(save, home, homeRoster);
        lineups.ensureConfigured(save, away, awayRoster);
        if (homeRoster.size() < 10 || awayRoster.size() < 10) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "경기를 진행하려면 양쪽 선수단이 10명 이상이어야 합니다.");
        }

        return view(runSimulation(save, null, homeRoster, awayRoster));
    }

    @Transactional
    public GameMatch simulateScheduled(SaveGame save, ScheduledGame scheduled) {
        if (scheduled.isCompleted()) {
            return matches.findById(scheduled.getCompletedMatchId())
                    .orElseThrow(() -> new IllegalStateException("Scheduled result is missing"));
        }
        Optional<GameMatch> existing = matches.findByScheduledGameId(scheduled.getId());
        if (existing.isPresent()) {
            scheduled.complete(existing.get().getId());
            return existing.get();
        }
        List<GamePlayer> homeRoster = roster(save.getId(), scheduled.getHomeTeamCode());
        List<GamePlayer> awayRoster = roster(save.getId(), scheduled.getAwayTeamCode());
        lineups.ensureConfigured(save, scheduled.getHomeTeamCode(), homeRoster);
        lineups.ensureConfigured(save, scheduled.getAwayTeamCode(), awayRoster);
        GameMatch match = runSimulation(save, scheduled, homeRoster, awayRoster);
        scheduled.complete(match.getId());
        return match;
    }

    private GameMatch runSimulation(SaveGame save, ScheduledGame scheduled,
                                    List<GamePlayer> homeRoster, List<GamePlayer> awayRoster) {
        String home = scheduled == null ? save.getTeamCode() : scheduled.getHomeTeamCode();
        String away = scheduled == null ? awayRoster.getFirst().getTeamCode() : scheduled.getAwayTeamCode();

        long seed = ThreadLocalRandom.current().nextLong();
        BasketballGameEngine.Result result = new BasketballGameEngine(seed).simulate(
                teamInput(home, homeRoster, tactic(save.getId(), home)),
                teamInput(away, awayRoster, tactic(save.getId(), away)));
        validateResult(result, homeRoster, awayRoster);
        GameMatch match = matches.save(scheduled == null
                ? new GameMatch(save, home, away, seed, result.homeScore(), result.awayScore(),
                result.homePeriodScores(), result.awayPeriodScores(), result.overtimeCount())
                : new GameMatch(save, scheduled, seed, result.homeScore(), result.awayScore(),
                result.homePeriodScores(), result.awayPeriodScores(), result.overtimeCount()));
        Map<Long, GamePlayer> byId = new HashMap<>();
        homeRoster.forEach(player -> byId.put(player.getId(), player));
        awayRoster.forEach(player -> byId.put(player.getId(), player));
        stats.saveAll(result.playerResults().values().stream().map(resultStat -> {
            GamePlayer player = byId.get(resultStat.playerId());
            return new PlayerStat(match, player, player.getTeamCode(), resultStat);
        }).toList());
        return match;
    }

    @Transactional(readOnly = true)
    public List<MatchSummary> list(String key, UUID saveId) {
        owned(key, saveId);
        return matches.findBySaveIdOrderByCompletedAtDesc(saveId).stream().map(this::summary).toList();
    }

    @Transactional(readOnly = true)
    public MatchHistory history(String key, UUID saveId, Integer year, String team, MatchType type,
                                String sort, int page, int size) {
        SaveGame save = owned(key, saveId);
        if (page < 0 || page > 10_000 || size < 1 || size > 50
                || year != null && (year < 2019 || year > save.getSeasonEndYear())
                || !List.of("asc", "desc").contains(sort)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "경기 조회 조건을 확인하세요.");
        }
        boolean practice = type == MatchType.PRACTICE;
        Sort recent = Sort.by(Sort.Direction.DESC, "gameDate", "completedAt", "id");
        var order = sort.equals("desc") ? recent : recent.reverse();
        var results = matches.history(saveId, year, team, type, practice, PageRequest.of(page, size, order));
        var items = results.map(this::summary).getContent();
        MatchSummary latest = page == 0 && sort.equals("desc")
                ? items.stream().findFirst().orElse(null)
                : matches.history(saveId, year, team, type, practice, PageRequest.of(0, 1, recent))
                        .stream().findFirst().map(this::summary).orElse(null);
        return new MatchHistory(items, results.getTotalElements(), page, size, latest);
    }

    public record MatchHistory(List<MatchSummary> items, long total, int page, int size, MatchSummary latest) {}

    @Transactional(readOnly = true)
    public MatchView detail(String key, UUID saveId, UUID matchId) {
        owned(key, saveId);
        GameMatch match = matches.findByIdAndSaveId(matchId, saveId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return view(match);
    }

    private SaveGame owned(String key, UUID saveId) {
        return saves.findByIdAndOwnerHash(saveId, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private SaveGame locked(String key, UUID saveId) {
        return saves.findOwnedForUpdate(saveId, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    private void validateOpponent(SaveGame save, String opponent) {
        if (opponent == null || opponent.equals(save.getTeamCode())
                || players.findBySaveIdAndTeamCode(save.getId(), opponent).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Select another valid team");
        }
    }

    private List<GamePlayer> roster(UUID saveId, String team) {
        List<GamePlayer> roster = players.findBySaveIdAndTeamCodeOrderById(saveId, team);
        if (roster.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Roster not found");
        return roster;
    }

    private Tactic tactic(UUID saveId, String team) {
        return tactics.findBySaveIdAndTeamCode(saveId, team)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "Tactic not configured"));
    }

    private BasketballGameEngine.TeamInput teamInput(String code, List<GamePlayer> roster, Tactic tactic) {
        List<BasketballGameEngine.PlayerInput> inputs = roster.stream().map(player ->
                new BasketballGameEngine.PlayerInput(player.getId(), player.getName(), player.getPosition(),
                        player.getRatings(), player.isStarter(), player.getRotationMinutes())).toList();
        return new BasketballGameEngine.TeamInput(code, inputs, new BasketballGameEngine.TacticInput(
                tactic.getOffenseStyle(), tactic.getDefenseStyle(), tactic.getPaceStyle(),
                tactic.getFeaturedPlayerId()));
    }

    private void validateResult(BasketballGameEngine.Result result, List<GamePlayer> home,
                                List<GamePlayer> away) {
        int homePoints = home.stream().mapToInt(player -> result.playerResults().get(player.getId()).points()).sum();
        int awayPoints = away.stream().mapToInt(player -> result.playerResults().get(player.getId()).points()).sum();
        int expectedSeconds = 14_400 + result.overtimeCount() * 1_500;
        int homeSeconds = home.stream().mapToInt(player -> result.playerResults().get(player.getId()).secondsPlayed()).sum();
        int awaySeconds = away.stream().mapToInt(player -> result.playerResults().get(player.getId()).secondsPlayed()).sum();
        boolean invalidStat = result.playerResults().values().stream().anyMatch(stat ->
                stat.points() != (stat.fieldGoalsMade() - stat.threePointersMade()) * 2
                        + stat.threePointersMade() * 3 + stat.freeThrowsMade()
                || stat.starter() && stat.secondsPlayed() > BasketballGameEngine.MAX_MINUTES * 60
                        || stat.fieldGoalsMade() > stat.fieldGoalsAttempted()
                        || stat.threePointersMade() > stat.threePointersAttempted()
                        || stat.threePointersAttempted() > stat.fieldGoalsAttempted()
                        || stat.freeThrowsMade() > stat.freeThrowsAttempted());
        if (homePoints != result.homeScore() || awayPoints != result.awayScore()
                || homeSeconds != expectedSeconds || awaySeconds != expectedSeconds || invalidStat) {
            throw new IllegalStateException("Simulation invariant failed; match was not stored");
        }
    }

    private MatchView view(GameMatch match) {
        List<PlayerStatView> boxScore = stats.findByMatchIdOrderByTeamCodeAscStarterDescPointsDesc(match.getId())
                .stream().map(stat -> new PlayerStatView(stat.getGamePlayer().getId(),
                        stat.getGamePlayer().getName(), stat.getGamePlayer().getPosition(), stat.getTeamCode(),
                        stat.isStarter(), stat.getSecondsPlayed(), stat.getPoints(), stat.getRebounds(),
                        stat.getAssists(), stat.getSteals(), stat.getBlocks(), stat.getTurnovers(), stat.getFouls(),
                        stat.getFieldGoalsMade(), stat.getFieldGoalsAttempted(), stat.getThreePointersMade(),
                        stat.getThreePointersAttempted(), stat.getFreeThrowsMade(), stat.getFreeThrowsAttempted()))
                .toList();
        return new MatchView(summary(match), match.getHomePeriodScores(), match.getAwayPeriodScores(), boxScore);
    }

    private MatchSummary summary(GameMatch match) {
        return new MatchSummary(match.getId(), match.getGameDate(), match.getMatchType(), match.getHomeTeamCode(),
                match.getAwayTeamCode(), match.getHomeScore(), match.getAwayScore(),
                match.getOvertimeCount(), match.getCompletedAt(), Math.max(2019, match.getSeasonEndYear()));
    }

    private static TacticView tacticView(Tactic tactic) {
        return new TacticView(tactic.getOffenseStyle(), tactic.getDefenseStyle(), tactic.getPaceStyle(),
                tactic.getFeaturedPlayerId());
    }

    public record MatchupView(String homeTeamCode, String awayTeamCode, List<GamePlayer.View> homeRoster,
                              List<GamePlayer.View> awayRoster, TacticView homeTactic,
                              TacticView awayTactic) {}
    public record TacticView(OffenseStyle offenseStyle, DefenseStyle defenseStyle, PaceStyle paceStyle,
                             Long featuredPlayerId) {}
    public record LineupRequest(String opponentTeamCode, List<LineupService.RotationRequest> rotation) {}
    public record AutoLineupRequest(String opponentTeamCode, String mode) {}
    public record LineupNeeds(List<String> missingPositions, int playersNeeded) {}
    public record TacticRequest(OffenseStyle offenseStyle, DefenseStyle defenseStyle, PaceStyle paceStyle,
                                Long featuredPlayerId) {}
    public record SimulateRequest(String opponentTeamCode) {}
    public record MatchSummary(UUID id, java.time.LocalDate gameDate, MatchType matchType, String homeTeamCode,
                               String awayTeamCode, int homeScore, int awayScore, int overtimeCount,
                               java.time.Instant completedAt, int seasonEndYear) {}
    public record MatchView(MatchSummary match, List<Integer> homePeriodScores,
                            List<Integer> awayPeriodScores, List<PlayerStatView> boxScore) {}
    public record PlayerStatView(Long playerId, String name, String position, String teamCode,
                                 boolean starter, int secondsPlayed, int points, int rebounds,
                                 int assists, int steals, int blocks, int turnovers, int fouls,
                                 int fieldGoalsMade, int fieldGoalsAttempted, int threePointersMade,
                                 int threePointersAttempted, int freeThrowsMade, int freeThrowsAttempted) {}
}
