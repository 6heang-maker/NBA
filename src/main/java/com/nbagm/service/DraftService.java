package com.nbagm.service;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.*;
import com.nbagm.market.TradeValues;
import com.nbagm.repository.*;
import com.nbagm.season.DraftRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class DraftService {
    private final MarketStateService market;
    private final OffseasonRepository offseasons;
    private final GamePickRepository picks;
    private final PlayerRepository catalog;
    private final GamePlayerRepository players;
    private final RookieRightRepository rights;
    private final StandingsService standings;
    private final SeasonService seasons;

    public DraftService(MarketStateService market, OffseasonRepository offseasons, GamePickRepository picks,
                        PlayerRepository catalog, GamePlayerRepository players, RookieRightRepository rights,
                        StandingsService standings, SeasonService seasons) {
        this.market = market;
        this.offseasons = offseasons;
        this.picks = picks;
        this.catalog = catalog;
        this.players = players;
        this.rights = rights;
        this.standings = standings;
        this.seasons = seasons;
    }

    @Transactional(readOnly = true)
    public DraftView view(String key, UUID id, Integer year) {
        SaveGame save = market.owned(key, id);
        int draftYear = year == null ? save.getSeasonEndYear() : year;
        Offseason offseason = offseasons.findBySaveIdAndCompletedYear(id, draftYear)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "해당 연도의 드래프트를 찾을 수 없습니다."));
        return view(save, offseason);
    }

    @Transactional
    public DraftView lottery(String key, UUID id) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = active(save);
        if (offseason.getLotteryOn() != null) return view(save, offseason);
        if (available(save, offseason).size() < 60) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "카탈로그에 지명 가능한 후보가 60명 이상 필요합니다.");
        }
        seasons.advanceClock(save, offseason.getDraftDay());
        var results = standings.standings(id, offseason.getCompletedYear());
        var overall = results.values().stream().flatMap(Collection::stream)
                .sorted(Comparator.comparingDouble(StandingsService.StandingView::winPercentage)
                        .thenComparingInt(StandingsService.StandingView::pointDifferential)
                        .thenComparingInt(StandingsService.StandingView::pointsFor)
                        .thenComparing(Comparator.comparingInt(StandingsService.StandingView::lotteryOrder).reversed()))
                .map(StandingsService.StandingView::teamCode).toList();
        Set<String> lotteryTeams = results.values().stream().flatMap(Collection::stream)
                .filter(team -> team.rank() > 8).map(StandingsService.StandingView::teamCode).collect(Collectors.toSet());
        var firstRound = DraftRules.firstRound(overall, lotteryTeams,
                new Random(save.getId().getMostSignificantBits() ^ (31L * offseason.getCompletedYear())));
        List<GamePick> draft = draftPicks(save, offseason);
        if (draft.size() != 60) throw new IllegalStateException("Draft needs 60 picks");
        for (GamePick pick : draft) {
            List<String> order = pick.getDraftRound() == 1 ? firstRound : overall;
            int index = order.indexOf(pick.getOriginalTeam());
            if (index < 0) throw new IllegalStateException("Draft pick is missing its original team");
            pick.assignNumber(index + 1 + (pick.getDraftRound() - 1) * 30);
        }
        offseason.holdLottery(save.getGameDate());
        return view(save, offseason);
    }

    @Transactional
    public DraftView select(String key, UUID id, PickRequest request) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = activeDraft(save);
        if (request == null || request.pickId() == null || request.sourcePlayerId() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "지명권과 선수를 선택하세요.");
        }
        GamePick next = nextPick(save, offseason);
        if (!next.getId().equals(request.pickId()) || !save.getTeamCode().equals(next.getOwnerTeam())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "현재 내 구단이 보유한 지명권의 차례가 아닙니다.");
        }
        Player player = available(save, offseason).stream().filter(candidate -> candidate.data().id().equals(request.sourcePlayerId()))
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "지명 가능한 후보가 아닙니다."));
        draft(save, offseason, next, player, false);
        if (request.autoContinue()) automate(save, offseason, false);
        else finishIfReady(save, offseason);
        return view(save, offseason);
    }

    @Transactional
    public DraftView advance(String key, UUID id, AdvanceMode mode) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = active(save);
        if (offseason.getDraftEndedOn() != null) return view(save, offseason);
        if (mode == null || offseason.getLotteryOn() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "로터리와 지명 순서 확정이 먼저 필요합니다.");
        }
        automate(save, offseason, mode == AdvanceMode.ALL);
        return view(save, offseason);
    }

    private void automate(SaveGame save, Offseason offseason, boolean all) {
        var state = market.load(save);
        List<Player> remaining = new ArrayList<>(available(save, offseason));
        var selected = rights.findByOffseasonIdOrderByPickNumber(offseason.getId());
        Map<String, List<GamePlayer>> expectedRosters = new HashMap<>();
        state.clubs().forEach((code, club) -> expectedRosters.put(code, new ArrayList<>(club.roster())));
        for (RookieRight right : selected) {
            if (right.getStatus() == RookieRight.Status.UNSIGNED) expectedRosters.get(right.getTeamCode()).add(right.getPlayer());
        }
        for (GamePick pick : draftPicks(save, offseason)) {
            if (pick.isUsed()) continue;
            String team = pick.getOwnerTeam();
            if (!all && save.getTeamCode().equals(team)) break;
            List<GamePlayer> roster = expectedRosters.get(team);
            var direction = state.clubs().get(team).direction();
            Random jitter = new Random(save.getId().getLeastSignificantBits() ^ (1009L * offseason.getCompletedYear())
                    ^ pick.getPickNumber());
            Player best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Player candidate : remaining) {
                Catalog.Player data = candidate.data();
                double score = DraftRules.autoValue(data, TradeValues.positionNeed(roster, data.position(), null),
                        direction, 4 * jitter.nextDouble() - 2);
                if (score > bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
            if (best == null) throw new IllegalStateException("Not enough draft candidates");
            roster.add(draft(save, offseason, pick, best, true));
            remaining.remove(best);
        }
        finishIfReady(save, offseason);
    }

    private GamePlayer draft(SaveGame save, Offseason offseason, GamePick pick, Player candidate, boolean automatic) {
        var terms = DraftRules.rookieTerms(pick.getPickNumber());
        GamePlayer player = new GamePlayer(save, candidate, 0);
        player.setDraftRights(pick.getOwnerTeam());
        players.save(player);
        pick.use();
        rights.save(new RookieRight(offseason, player, pick, terms.annualSalary(), terms.years(), automatic));
        return player;
    }

    private void finishIfReady(SaveGame save, Offseason offseason) {
        if (offseason.getDraftEndedOn() != null || draftPicks(save, offseason).stream().anyMatch(pick -> !pick.isUsed())) return;
        Set<String> known = registered(save);
        List<Player> pool = new ArrayList<>(catalog.findByEntryTypeAndEntryYearOrderById("DRAFT", offseason.getCompletedYear()));
        pool.addAll(catalog.findByEntryTypeAndEntryYearOrderById("DEBUT", offseason.getCompletedYear() + 1));
        players.saveAll(pool.stream().filter(source -> known.add(source.data().id()))
                .map(source -> new GamePlayer(save, source, 0)).toList());
        offseason.completeDraft(save.getGameDate());
    }

    private List<Player> available(SaveGame save, Offseason offseason) {
        Set<String> known = registered(save);
        return catalog.findByEntryTypeAndEntryYearOrderById("DRAFT", offseason.getCompletedYear()).stream()
                .filter(player -> !known.contains(player.data().id())).toList();
    }

    private Set<String> registered(SaveGame save) {
        return market.rosters(save).all().values().stream().map(GamePlayer::getSourceId).collect(Collectors.toSet());
    }

    private List<GamePick> draftPicks(SaveGame save, Offseason offseason) {
        return picks.findBySaveIdOrderById(save.getId()).stream().filter(pick -> pick.getDraftYear() == offseason.getCompletedYear())
                .sorted(Comparator.comparing(GamePick::getPickNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(GamePick::getDraftRound).thenComparing(GamePick::getOriginalTeam)).toList();
    }

    private GamePick nextPick(SaveGame save, Offseason offseason) {
        return draftPicks(save, offseason).stream().filter(pick -> !pick.isUsed()).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "드래프트가 끝났습니다."));
    }

    private Offseason active(SaveGame save) {
        if (save.getSeasonPhase() != SeasonPhase.OFFSEASON) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "지금은 오프시즌이 아닙니다.");
        }
        return offseasons.findBySaveIdAndCompletedYear(save.getId(), save.getSeasonEndYear()).orElseThrow();
    }

    private Offseason activeDraft(SaveGame save) {
        Offseason offseason = active(save);
        if (offseason.getLotteryOn() == null || offseason.getDraftEndedOn() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "진행 중인 드래프트가 없습니다.");
        }
        return offseason;
    }

    private DraftView view(SaveGame save, Offseason offseason) {
        List<PickView> order = draftPicks(save, offseason).stream().map(pick -> new PickView(pick.getId(), pick.getPickNumber(),
                pick.getDraftRound(), pick.getOriginalTeam(), pick.getOwnerTeam(), pick.isUsed())).toList();
        var choices = rights.findByOffseasonIdOrderByPickNumber(offseason.getId()).stream().map(DraftService::rightView).toList();
        var remaining = available(save, offseason).stream().map(Player::data)
                .sorted(Comparator.comparingDouble(DraftRules::prospectValue).reversed().thenComparing(Catalog.Player::id)).toList();
        List<Prospect> prospects = new ArrayList<>();
        for (int i = 0; i < remaining.size(); i++) prospects.add(new Prospect(remaining.get(i), i + choices.size() + 1));
        PickView next = offseason.getLotteryOn() == null ? null : order.stream().filter(pick -> !pick.used()).findFirst().orElse(null);
        return new DraftView(offseason.getCompletedYear(), offseason.getDraftDay(), offseason.getLotteryOn(),
                offseason.getDraftEndedOn(), next, order, prospects, choices);
    }

    static RightView rightView(RookieRight right) {
        return new RightView(right.getId(), right.getPlayer().view(), right.getPickNumber(), right.getPick().getDraftRound(),
                right.getPick().getOriginalTeam(), right.getTeamCode(), right.getAnnualSalary(),
                right.getContractYears(), right.getStatus(), right.isAutomatic(), right.getResolvedOn());
    }

    public enum AdvanceMode { TO_USER, ALL }
    public record PickRequest(Long pickId, String sourcePlayerId, boolean autoContinue) {}
    public record Prospect(Catalog.Player player, int projectedPick) {}
    public record PickView(Long id, Integer number, int round, String originalTeam, String ownerTeam, boolean used) {}
    public record RightView(Long id, GamePlayer.View player, int number, int round, String originalTeam, String team,
                            long annualSalary, int years, RookieRight.Status status, boolean automatic, LocalDate resolvedOn) {}
    public record DraftView(int draftYear, LocalDate draftDay, LocalDate lotteryOn, LocalDate draftEndedOn, PickView nextPick,
                            List<PickView> order, List<Prospect> prospects, List<RightView> results) {}
}
