package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.*;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@Service
public class SeasonService {
    private final SaveGameRepository saves;
    private final ScheduledGameRepository schedule;
    private final GameMatchRepository matches;
    private final SeasonTeamRepository seasonTeams;
    private final PlayoffSeriesRepository series;
    private final SeasonInitializer initializer;
    private final MatchService simulator;
    private final StandingsService standings;
    private final List<SeasonEventHandler> eventHandlers;
    private final OffseasonRepository offseasons;

    public SeasonService(SaveGameRepository saves, ScheduledGameRepository schedule,
                         GameMatchRepository matches, SeasonTeamRepository seasonTeams,
                         PlayoffSeriesRepository series, SeasonInitializer initializer,
                         MatchService simulator, StandingsService standings,
                         Optional<List<SeasonEventHandler>> eventHandlers, OffseasonRepository offseasons) {
        this.saves = saves; this.schedule = schedule; this.matches = matches;
        this.seasonTeams = seasonTeams; this.series = series; this.initializer = initializer;
        this.simulator = simulator; this.standings = standings;
        this.eventHandlers = eventHandlers.orElseGet(List::of);
        this.offseasons = offseasons;
    }

    @Transactional
    public Dashboard dashboard(String key, UUID saveId) {
        SaveGame save = locked(key, saveId);
        initializer.ensureInitialized(save);
        finishRegularSeasonIfReady(save);
        return dashboard(save);
    }

    @Transactional
    public Dashboard advance(String key, UUID saveId, AdvanceRequest request) {
        if (request == null || request.action() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Advance action is required");
        }
        SaveGame save = locked(key, saveId);
        if (save.isFinished()) return dashboard(save);
        initializer.ensureInitialized(save);
        LocalDate target = targetDate(save, request.action());
        simulateThrough(save, target);
        finishRegularSeasonIfReady(save);
        return dashboard(save);
    }

    @Transactional
    public Dashboard simulateGame(String key, UUID saveId, UUID gameId) {
        SaveGame save = locked(key, saveId);
        initializer.ensureInitialized(save);
        ScheduledGame game = schedule.findByIdAndSaveId(gameId, saveId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        if (game.isCompleted()) return dashboard(save);
        if (game.getSeasonEndYear() != save.getSeasonEndYear() || save.getSeasonPhase() == SeasonPhase.OFFSEASON) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 시즌 경기만 진행할 수 있습니다.");
        }
        if (game.getGameDate().isAfter(save.getGameDate())) {
            simulateThrough(save, game.getGameDate().minusDays(1));
        }
        advanceClock(save, game.getGameDate());
        simulateAndProcess(save, game);
        finishRegularSeasonIfReady(save);
        return dashboard(save);
    }

    @Transactional
    public Dashboard skipSeries(String key, UUID saveId, UUID seriesId) {
        SaveGame save = locked(key, saveId);
        PlayoffSeries target = series.findByIdAndSaveId(seriesId, saveId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        while (!target.isComplete()) {
            ScheduledGame next = schedule.findFirstBySaveIdAndPlayoffSeriesIdAndCompletedMatchIdIsNullOrderBySeriesGameNumberAsc(
                    saveId, seriesId).orElseThrow(() -> new IllegalStateException("Series has no next game"));
            if (next.getGameDate().isAfter(save.getGameDate())) {
                simulateThrough(save, next.getGameDate().minusDays(1));
            }
            advanceClock(save, next.getGameDate());
            simulateAndProcess(save, next);
        }
        return dashboard(save);
    }

    @Transactional
    public Dashboard skipPlayoffs(String key, UUID saveId) {
        SaveGame save = locked(key, saveId);
        initializer.ensureInitialized(save);
        if (save.getSeasonPhase() == SeasonPhase.REGULAR_SEASON) {
            simulateThrough(save, regularSeasonEnd(save));
            finishRegularSeasonIfReady(save);
        }
        while (save.getSeasonPhase() == SeasonPhase.PLAYOFFS) {
            ScheduledGame next = schedule.findFirstBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNullOrderByGameDateAscScheduleRoundAsc(
                    saveId, save.getSeasonEndYear(), MatchType.PLAYOFF)
                    .orElseThrow(() -> new IllegalStateException("Playoffs have no next game"));
            advanceClock(save, next.getGameDate());
            simulateAndProcess(save, next);
        }
        return dashboard(save);
    }

    @Transactional(readOnly = true)
    public List<ScheduleGameView> schedule(String key, UUID saveId, String team, MatchType type, Integer year) {
        int season = seasonYear(key, saveId, year);
        List<ScheduledGame> games = schedule.findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAscScheduleRoundAsc(
                saveId, season, type == null ? MatchType.REGULAR_SEASON : type);
        return games.stream().filter(game -> team == null || team.isBlank()
                || game.getHomeTeamCode().equals(team) || game.getAwayTeamCode().equals(team))
                .map(this::gameView).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, List<StandingsService.StandingView>> standings(String key, UUID saveId, Integer year) {
        return standings.standings(saveId, seasonYear(key, saveId, year));
    }

    @Transactional(readOnly = true)
    public List<SeriesView> playoffs(String key, UUID saveId, Integer year) {
        return seriesViews(saveId, seasonYear(key, saveId, year));
    }

    public int seasonYear(String key, UUID saveId, Integer requested) {
        int current = owned(key, saveId).getSeasonEndYear();
        if (requested == null) return current;
        if (requested < SeasonRules.FIRST_YEAR || requested > current) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "시즌을 찾을 수 없습니다.");
        }
        return requested;
    }

    private void simulateThrough(SaveGame save, LocalDate target) {
        if (save.getSeasonPhase() == SeasonPhase.PLAYOFFS) {
            // Each result can create the next playoff game, so re-read the first pending date.
            while (save.getSeasonPhase() == SeasonPhase.PLAYOFFS) {
                var next = schedule.findFirstBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNullOrderByGameDateAscScheduleRoundAsc(
                        save.getId(), save.getSeasonEndYear(), MatchType.PLAYOFF);
                if (next.isEmpty() || next.get().getGameDate().isAfter(target)) break;
                advanceClock(save, next.get().getGameDate());
                simulateAndProcess(save, next.get());
            }
        } else if (save.getSeasonPhase() == SeasonPhase.REGULAR_SEASON) {
            var games = schedule.findBySaveIdAndSeasonEndYearAndCompletedMatchIdIsNullAndGameDateLessThanEqualOrderByGameDateAscScheduleRoundAsc(
                    save.getId(), save.getSeasonEndYear(), target);
            for (ScheduledGame game : games) {
                advanceClock(save, game.getGameDate());
                simulateAndProcess(save, game);
            }
        }
        advanceClock(save, target);
    }

    void advanceClock(SaveGame save, LocalDate target) {
        advanceClock(save, target, false);
    }

    void advancePreparationClock(SaveGame save, LocalDate target) {
        advanceClock(save, target, true);
    }

    private void advanceClock(SaveGame save, LocalDate target, boolean preparing) {
        for (LocalDate date = save.getGameDate().plusDays(1); !date.isAfter(target) && !save.isFinished(); date = date.plusDays(1)) {
            save.advanceTo(date);
            for (SeasonEventHandler handler : eventHandlers) {
                if (preparing) handler.onPreparationDate(save, date);
                else handler.onDate(save, date);
            }
        }
    }

    private void simulateAndProcess(SaveGame save, ScheduledGame game) {
        if (game.isCompleted()) return;
        GameMatch match = simulator.simulateScheduled(save, game);
        if (game.getMatchType() == MatchType.PLAYOFF) processPlayoffResult(save, game, match);
    }

    private void finishRegularSeasonIfReady(SaveGame save) {
        if (save.getSeasonPhase() != SeasonPhase.REGULAR_SEASON) return;
        long completed = schedule.countBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNotNull(
                save.getId(), save.getSeasonEndYear(), MatchType.REGULAR_SEASON);
        if (completed != 645) return;
        createFirstRound(save);
        save.setSeasonPhase(SeasonPhase.PLAYOFFS);
        save.advanceTo(regularSeasonEnd(save));
    }

    private void createFirstRound(SaveGame save) {
        if (!series.forSeason(save.getId(), save.getSeasonEndYear()).isEmpty()) return;
        Map<String, List<StandingsService.StandingView>> table = standings.standings(save.getId(), save.getSeasonEndYear());
        LocalDate start = SeasonRules.forYear(save.getSeasonEndYear()).playoffStart();
        for (String conference : List.of("EAST", "WEST")) {
            List<StandingsService.StandingView> ranked = table.get(conference);
            for (int seed = 1; seed <= 8; seed++) {
                SeasonTeam team = seasonTeams.findBySaveIdAndTeamCode(save.getId(), ranked.get(seed - 1).teamCode()).orElseThrow();
                team.setPlayoffSeed(seed);
            }
            int[][] pairs = {{1, 8}, {2, 7}, {3, 6}, {4, 5}};
            for (int order = 0; order < pairs.length; order++) {
                int high = pairs[order][0], low = pairs[order][1];
                createSeries(save, PlayoffRound.FIRST_ROUND, conference, order + 1,
                        ranked.get(high - 1).teamCode(), high, ranked.get(low - 1).teamCode(), low, start);
            }
        }
    }

    private PlayoffSeries createSeries(SaveGame save, PlayoffRound round, String conference,
                                       int order, String firstTeam, int firstSeed,
                                       String secondTeam, int secondSeed, LocalDate start) {
        boolean firstHigher = firstSeed <= secondSeed;
        PlayoffSeries created = series.save(new PlayoffSeries(save, round, conference, order,
                firstHigher ? firstTeam : secondTeam, Math.min(firstSeed, secondSeed),
                firstHigher ? secondTeam : firstTeam, Math.max(firstSeed, secondSeed), start));
        createNextSeriesGame(save, created);
        return created;
    }

    private void processPlayoffResult(SaveGame save, ScheduledGame game, GameMatch match) {
        PlayoffSeries current = series.findByIdAndSaveId(game.getPlayoffSeriesId(), save.getId()).orElseThrow();
        current.recordWinner(match.getHomeScore() > match.getAwayScore()
                ? match.getHomeTeamCode() : match.getAwayTeamCode());
        if (!current.isComplete()) createNextSeriesGame(save, current);
        else advanceBracketIfReady(save, current.getPlayoffRound(), game.getGameDate());
    }

    private void advanceBracketIfReady(SaveGame save, PlayoffRound round, LocalDate lastDate) {
        List<PlayoffSeries> current = series.inRound(save.getId(), save.getSeasonEndYear(), round);
        int expected = switch (round) { case FIRST_ROUND -> 8; case SECOND_ROUND -> 4;
            case CONFERENCE_FINAL -> 2; case NBA_FINAL -> 1; };
        if (current.size() != expected || current.stream().anyMatch(item -> !item.isComplete())) return;
        LocalDate nextStart = current.stream().map(item -> item.getStartDate().plusDays(item.gamesPlayed() * 2L))
                .max(LocalDate::compareTo).orElse(lastDate).plusDays(2);
        if (round == PlayoffRound.NBA_FINAL) {
            save.advanceTo(lastDate);
            save.setSeasonPhase(SeasonPhase.COMPLETE);
            if (save.isFinished()) eventHandlers.forEach(handler -> handler.onGameFinished(save));
            return;
        }
        if (round == PlayoffRound.FIRST_ROUND) {
            for (String conference : List.of("EAST", "WEST")) {
                List<PlayoffSeries> conferenceSeries = current.stream().filter(s -> s.getConference().equals(conference))
                        .sorted(Comparator.comparingInt(PlayoffSeries::getBracketOrder)).toList();
                createFromWinners(save, PlayoffRound.SECOND_ROUND, conference, 1,
                        conferenceSeries.get(0), conferenceSeries.get(3), nextStart);
                createFromWinners(save, PlayoffRound.SECOND_ROUND, conference, 2,
                        conferenceSeries.get(1), conferenceSeries.get(2), nextStart);
            }
        } else if (round == PlayoffRound.SECOND_ROUND) {
            for (String conference : List.of("EAST", "WEST")) {
                List<PlayoffSeries> conferenceSeries = current.stream().filter(s -> s.getConference().equals(conference))
                        .sorted(Comparator.comparingInt(PlayoffSeries::getBracketOrder)).toList();
                createFromWinners(save, PlayoffRound.CONFERENCE_FINAL, conference, 1,
                        conferenceSeries.get(0), conferenceSeries.get(1), nextStart);
            }
        } else {
            PlayoffSeries east = current.stream().filter(s -> s.getConference().equals("EAST")).findFirst().orElseThrow();
            PlayoffSeries west = current.stream().filter(s -> s.getConference().equals("WEST")).findFirst().orElseThrow();
            createFromWinners(save, PlayoffRound.NBA_FINAL, "FINAL", 1, east, west, nextStart);
        }
    }

    private void createFromWinners(SaveGame save, PlayoffRound round, String conference, int order,
                                   PlayoffSeries first, PlayoffSeries second, LocalDate start) {
        int firstSeed = playoffSeed(save.getId(), first.getWinnerTeam());
        int secondSeed = playoffSeed(save.getId(), second.getWinnerTeam());
        createSeries(save, round, conference, order, first.getWinnerTeam(), firstSeed,
                second.getWinnerTeam(), secondSeed, start);
    }

    private int playoffSeed(UUID saveId, String team) {
        return seasonTeams.findBySaveIdAndTeamCode(saveId, team).orElseThrow().getPlayoffSeed();
    }

    private void createNextSeriesGame(SaveGame save, PlayoffSeries current) {
        int gameNumber = current.gamesPlayed() + 1;
        boolean highHome = switch (current.getWinsRequired()) {
            case 2 -> gameNumber == 1 || gameNumber == 3;
            case 3 -> gameNumber == 1 || gameNumber == 2 || gameNumber == 5;
            default -> gameNumber == 1 || gameNumber == 2 || gameNumber == 5 || gameNumber == 7;
        };
        String home = highHome ? current.getHigherSeedTeam() : current.getLowerSeedTeam();
        String away = highHome ? current.getLowerSeedTeam() : current.getHigherSeedTeam();
        LocalDate date = current.getStartDate().plusDays((gameNumber - 1L) * 2);
        schedule.save(new ScheduledGame(save, date, home, away, MatchType.PLAYOFF,
                100 + current.getPlayoffRound().ordinal() * 10 + gameNumber,
                current.getId(), gameNumber));
    }

    private LocalDate targetDate(SaveGame save, AdvanceAction action) {
        if (action == AdvanceAction.NEXT_TEAM_GAME) {
            MatchType type = save.getSeasonPhase() == SeasonPhase.REGULAR_SEASON
                    ? MatchType.REGULAR_SEASON : MatchType.PLAYOFF;
            return schedule.findNextForTeam(save.getId(), save.getSeasonEndYear(), type, save.getTeamCode()).stream().findFirst()
                    .map(ScheduledGame::getGameDate).orElse(save.getGameDate());
        }
        LocalDate target = switch (action) {
            case ONE_DAY -> save.getGameDate().plusDays(1);
            case ONE_WEEK -> save.getGameDate().plusWeeks(1);
            case ONE_MONTH -> save.getGameDate().plusMonths(1);
            case TRADE_DEADLINE -> tradeDeadline(save);
            case REGULAR_SEASON_END -> regularSeasonEnd(save);
            default -> save.getGameDate();
        };
        if (save.getSeasonPhase() == SeasonPhase.REGULAR_SEASON && target.isAfter(regularSeasonEnd(save))) {
            target = regularSeasonEnd(save);
        }
        if (save.getSeasonPhase() == SeasonPhase.OFFSEASON) {
            Offseason offseason = offseasons.findBySaveIdAndCompletedYear(save.getId(), save.getSeasonEndYear()).orElseThrow();
            LocalDate limit = offseason.getDraftDay();
            if (offseason.getDraftEndedOn() != null) {
                LocalDate preseasonEnd = SeasonRules.forYear(save.rosterSeasonEndYear()).openingDay().minusDays(1);
                limit = save.getGameDate().isBefore(preseasonEnd) ? preseasonEnd : preseasonEnd.plusDays(30);
            }
            if (target.isAfter(limit)) target = limit;
        }
        return target.isBefore(save.getGameDate()) ? save.getGameDate() : target;
    }

    private Dashboard dashboard(SaveGame save) {
        Optional<ScheduledGame> next = schedule.findNextForTeam(save.getId(), save.getSeasonEndYear(),
                save.getSeasonPhase() == SeasonPhase.REGULAR_SEASON ? MatchType.REGULAR_SEASON : MatchType.PLAYOFF,
                save.getTeamCode()).stream().findFirst();
        long regularCompleted = schedule.countBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNotNull(
                save.getId(), save.getSeasonEndYear(), MatchType.REGULAR_SEASON);
        List<SeriesView> bracket = seriesViews(save.getId(), save.getSeasonEndYear());
        String champion = bracket.stream().filter(s -> s.round() == PlayoffRound.NBA_FINAL && s.complete())
                .map(SeriesView::winnerTeam).findFirst().orElse(null);
        return new Dashboard(save.getSeasonEndYear(), save.getGameDate(), save.getSeasonPhase(),
                tradeDeadline(save), regularSeasonEnd(save), regularCompleted, 645,
                next.map(this::gameView).orElse(null), standings.standings(save.getId(), save.getSeasonEndYear()), bracket, champion);
    }

    private List<SeriesView> seriesViews(UUID saveId, int year) {
        return series.forSeason(saveId, year).stream()
                .map(item -> new SeriesView(item.getId(), item.getPlayoffRound(), item.getConference(),
                        item.getBracketOrder(), item.getHigherSeedTeam(), item.getHigherSeed(),
                        item.getLowerSeedTeam(), item.getLowerSeed(), item.getWinsRequired(),
                        item.getHigherSeedWins(), item.getLowerSeedWins(), item.getWinnerTeam(), item.isComplete()))
                .toList();
    }

    private ScheduleGameView gameView(ScheduledGame game) {
        GameMatch result = game.getCompletedMatchId() == null ? null : matches.findById(game.getCompletedMatchId()).orElse(null);
        return new ScheduleGameView(game.getId(), game.getGameDate(), game.getMatchType(),
                game.getHomeTeamCode(), game.getAwayTeamCode(), game.getScheduleRound(),
                game.getPlayoffSeriesId(), game.getSeriesGameNumber(), game.isCompleted(),
                result == null ? null : result.getHomeScore(), result == null ? null : result.getAwayScore());
    }

    private SaveGame owned(String key, UUID id) {
        return saves.findByIdAndOwnerHash(id, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private SaveGame locked(String key, UUID id) {
        return saves.findOwnedForUpdate(id, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    private static LocalDate tradeDeadline(SaveGame save) {
        return SeasonRules.forYear(save.getSeasonEndYear()).tradeDeadline();
    }
    private static LocalDate regularSeasonEnd(SaveGame save) {
        return SeasonRules.forYear(save.getSeasonEndYear()).regularEnd();
    }

    public enum AdvanceAction { NEXT_TEAM_GAME, ONE_DAY, ONE_WEEK, ONE_MONTH, TRADE_DEADLINE, REGULAR_SEASON_END }
    public record AdvanceRequest(AdvanceAction action) {}
    public record ScheduleGameView(UUID id, LocalDate gameDate, MatchType matchType,
                                   String homeTeamCode, String awayTeamCode, int scheduleRound,
                                   UUID playoffSeriesId, int seriesGameNumber, boolean completed,
                                   Integer homeScore, Integer awayScore) {}
    public record SeriesView(UUID id, PlayoffRound round, String conference, int bracketOrder,
                             String higherSeedTeam, int higherSeed, String lowerSeedTeam, int lowerSeed,
                             int winsRequired, int higherSeedWins, int lowerSeedWins,
                             String winnerTeam, boolean complete) {}
    public record Dashboard(int seasonEndYear, LocalDate gameDate, SeasonPhase phase,
                            LocalDate tradeDeadline, LocalDate regularSeasonEnd,
                            long regularGamesCompleted, long regularGamesTotal,
                            ScheduleGameView nextTeamGame,
                            Map<String, List<StandingsService.StandingView>> standings,
                            List<SeriesView> playoffs, String champion) {}
}
