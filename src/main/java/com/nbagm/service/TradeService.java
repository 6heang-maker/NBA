package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.TradeValues.Direction;
import com.nbagm.repository.TradeRecordRepository;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@Service
public class TradeService {
    static final double MANUAL_MIN_RETURN = .88;
    static final double AUTOMATIC_MIN_RETURN = .92;
    private static final int MAX_PICKS_PER_SIDE = 180;
    private final MarketStateService market;
    private final TradeRecordRepository records;
    private final LineupService lineups;

    public TradeService(MarketStateService market, TradeRecordRepository records, LineupService lineups) {
        this.market = market;
        this.records = records;
        this.lineups = lineups;
    }

    @Transactional(readOnly = true)
    public TradeOptions options(String key, UUID saveId, String partnerTeam) {
        var save = market.owned(key, saveId);
        var state = market.load(save);
        String controlled = save.getTeamCode();
        if (!state.clubs().containsKey(partnerTeam) || controlled.equals(partnerTeam)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "다른 리그 구단을 선택하세요.");
        }
        var rules = SeasonRules.forYear(save.getSeasonEndYear());
        return new TradeOptions(save.getGameDate(), SeasonRules.forYear(save.rosterSeasonEndYear()).tradeDeadline(),
                rules.tradesOpen(save.getSeasonPhase(), save.getGameDate()), save.getSeasonPhase() == SeasonPhase.OFFSEASON,
                clubView(state, controlled, partnerTeam), clubView(state, partnerTeam, controlled));
    }

    @Transactional(readOnly = true)
    public TradePreview preview(String key, UUID saveId, TradeRequest request) {
        var save = market.owned(key, saveId);
        requireRequest(request);
        return evaluate(market.load(save), save.getTeamCode(), request.partnerTeam(),
                request.outgoing(), request.incoming(), false).preview();
    }

    @Transactional
    public TradeResult submit(String key, UUID saveId, TradeRequest request) {
        var save = market.locked(key, saveId);
        requireRequest(request);
        return execute(market.load(save), save.getTeamCode(), request.partnerTeam(),
                request.outgoing(), request.incoming(), false);
    }

    @Transactional(readOnly = true)
    public List<TradeView> history(String key, UUID saveId) {
        market.owned(key, saveId);
        return records.findBySaveIdOrderByGameDateDescIdDesc(saveId).stream().map(TradeService::view).toList();
    }

    // Both entry points use this path while holding the save row lock.
    TradeResult execute(MarketStateService.State state, String first, String second, Selection fromFirst,
                        Selection fromSecond, boolean automatic) {
        if (automatic && (first.equals(state.save().getTeamCode()) || second.equals(state.save().getTeamCode()))) {
            throw new IllegalArgumentException("Automatic trades must exclude the controlled team");
        }
        var evaluation = evaluate(state, first, second, fromFirst, fromSecond, automatic);
        var preview = evaluation.preview();
        if (!preview.acceptable()) return new TradeResult(preview, null);

        Bundle outgoing = evaluation.outgoing();
        Bundle incoming = evaluation.incoming();
        List<TradeRecord.Asset> assets = new ArrayList<>(outgoing.assets(first, second));
        assets.addAll(incoming.assets(second, first));
        outgoing.moveTo(second);
        incoming.moveTo(first);
        if (!outgoing.players().isEmpty() || !incoming.players().isEmpty()) {
            repairLineup(state.save(), first, state.clubs().get(first).roster(), outgoing, incoming);
            repairLineup(state.save(), second, state.clubs().get(second).roster(), incoming, outgoing);
        }
        var record = records.save(new TradeRecord(state.save(), first, second, automatic,
                preview.first().sentValue(), preview.first().receivedValue(),
                preview.second().sentValue(), preview.second().receivedValue(), assets));
        return new TradeResult(preview, view(record));
    }

    private void repairLineup(SaveGame save, String team, List<GamePlayer> previous, Bundle outgoing, Bundle incoming) {
        List<GamePlayer> updated = new ArrayList<>(previous);
        updated.removeAll(outgoing.players());
        updated.addAll(incoming.players());
        lineups.ensureConfigured(save, team, updated);
    }

    private Evaluation evaluate(MarketStateService.State state, String first, String second, Selection fromFirst,
                                Selection fromSecond, boolean automatic) {
        var save = state.save();
        var rules = SeasonRules.forYear(save.getSeasonEndYear());
        List<Issue> issues = new ArrayList<>();
        if (!rules.tradesOpen(save.getSeasonPhase(), save.getGameDate())) {
            issues.add(new Issue("TRADE_WINDOW", null, "트레이드는 개막일부터 마감일 당일까지 또는 오프시즌에 가능합니다."));
        }
        if (!state.clubs().containsKey(second) || first.equals(second)) {
            issues.add(new Issue("INVALID_PARTNER", second, "다른 리그 구단을 선택하세요."));
            return new Evaluation(new TradePreview(false, rules.tradeDeadline(), null, null, issues), null, null);
        }

        verifySelection(fromFirst, fromSecond, issues);
        Bundle outgoing = resolve(state, first, fromFirst, issues);
        Bundle incoming = resolve(state, second, fromSecond, issues);
        Side firstSide = side(state, first, outgoing, incoming, issues);
        Side secondSide = side(state, second, incoming, outgoing, issues);
        double minimum = automatic ? AUTOMATIC_MIN_RETURN : MANUAL_MIN_RETURN;
        verifyValue(firstSide, minimum, issues);
        verifyValue(secondSide, minimum, issues);
        return new Evaluation(new TradePreview(issues.isEmpty(), rules.tradeDeadline(), firstSide, secondSide,
                List.copyOf(issues)), outgoing, incoming);
    }

    private static void verifySelection(Selection first, Selection second, List<Issue> issues) {
        if (first.isEmpty() || second.isEmpty()) {
            issues.add(new Issue("EMPTY_SIDE", null, "양쪽 모두 최소 한 개의 자산을 제안해야 합니다."));
        }
        if (duplicateId(first.playerIds(), second.playerIds()) || duplicateId(first.pickIds(), second.pickIds())) {
            issues.add(new Issue("DUPLICATE_ASSET", null, "같은 자산을 거래에 두 번 포함할 수 없습니다."));
        }
    }

    private static boolean duplicateId(List<Long> first, List<Long> second) {
        Set<Long> unique = new HashSet<>(first);
        unique.addAll(second);
        return unique.size() != first.size() + second.size();
    }

    private static Bundle resolve(MarketStateService.State state, String owner, Selection selection,
                                  List<Issue> issues) {
        List<GamePlayer> players = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(selection.playerIds())) {
            GamePlayer player = state.players().get(id);
            if (player == null || !owner.equals(player.getTeamCode())) {
                issues.add(new Issue("PLAYER_OWNERSHIP", owner, "해당 구단 소속 선수가 아닙니다."));
            } else if (player.isRetired()) {
                issues.add(new Issue("PLAYER_RETIRED", owner, "은퇴 선수는 거래할 수 없습니다."));
            } else {
                players.add(player);
            }
        }
        List<GamePick> picks = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(selection.pickIds())) {
            GamePick pick = state.picks().get(id);
            if (pick == null || !owner.equals(pick.getOwnerTeam())) {
                issues.add(new Issue("PICK_OWNERSHIP", owner, "해당 구단이 보유한 지명권이 아닙니다."));
            } else if (pick.isUsed() || pick.getDraftYear() < state.save().getSeasonEndYear()) {
                issues.add(new Issue("PICK_UNAVAILABLE", owner, "이미 사용되었거나 지난 지명권입니다."));
            } else {
                picks.add(pick);
            }
        }
        return new Bundle(players, picks);
    }

    private static Side side(MarketStateService.State state, String team, Bundle sent, Bundle received,
                             List<Issue> issues) {
        var club = state.clubs().get(team);
        var projected = club.budget().project(received.salary() - sent.salary(),
                received.players().size() - sent.players().size());
        for (var violation : projected.violations(MarketStateService.requireMinimum(state.save()))) {
            issues.add(new Issue(violation.name(), team, violation.message()));
        }
        for (var future : club.future()) {
            int year = future.seasonEndYear();
            if (received.salaryIn(year) - sent.salaryIn(year) > future.capRoom()) {
                issues.add(new Issue("FUTURE_HARD_CAP", team, year + " 시즌의 확정 연봉과 예약 연봉이 하드캡을 초과합니다."));
            }
        }
        return new Side(team, club.direction(), sent.valueFor(state, team), received.valueFor(state, team),
                club.budget(), projected);
    }

    private static void verifyValue(Side side, double minimum, List<Issue> issues) {
        if (!hasEnoughValue(side.sentValue(), side.receivedValue(), minimum)) {
            issues.add(new Issue("INSUFFICIENT_VALUE", side.teamCode(), "받는 자산의 평가 가치가 부족합니다."));
        }
    }

    static boolean hasEnoughValue(double sent, double received, double minimum) {
        return received >= minimum * sent;
    }

    private static void requireRequest(TradeRequest request) {
        if (request == null || request.partnerTeam() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "거래 상대와 자산을 지정하세요.");
        }
        for (Selection side : List.of(request.outgoing(), request.incoming())) {
            if (side.playerIds().size() > ClubBudget.MAX_ROSTER || side.pickIds().size() > MAX_PICKS_PER_SIDE
                    || side.playerIds().stream().anyMatch(Objects::isNull)
                    || side.pickIds().stream().anyMatch(Objects::isNull)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "잘못된 거래 자산 목록입니다.");
            }
        }
    }

    private static TradeClub clubView(MarketStateService.State state, String team, String partner) {
        var club = state.clubs().get(team);
        return new TradeClub(team, club.direction(), club.budget(), club.roster().stream()
                .filter(p -> !p.isRetired()).map(p -> new TradePlayer(p.view(), state.value(p, team), state.value(p, partner)))
                .toList(), club.picks().stream().map(p -> new TradePick(p.getId(), p.getDraftYear(), p.getDraftRound(),
                p.getOriginalTeam(), p.getOwnerTeam(), p.isUsed() || p.getDraftYear() < state.save().getSeasonEndYear(),
                state.projectedPick(p), state.value(p, team), state.value(p, partner))).toList());
    }

    private static TradeView view(TradeRecord record) {
        return new TradeView(record.getId(), record.getGameDate(), record.getFirstTeam(), record.getSecondTeam(),
                record.isAutomatic(), record.getFirstSentValue(), record.getFirstReceivedValue(),
                record.getSecondSentValue(), record.getSecondReceivedValue(), record.getAssets(), record.isOffseason());
    }

    private record Evaluation(TradePreview preview, Bundle outgoing, Bundle incoming) {}

    record Bundle(List<GamePlayer> players, List<GamePick> picks) {
        long salary() { return players.stream().mapToLong(GamePlayer::getSalary).sum(); }
        long salaryIn(int year) { return players.stream().mapToLong(player -> player.salaryInSeason(year)).sum(); }
        double valueFor(MarketStateService.State state, String team) {
            return players.stream().mapToDouble(p -> state.value(p, team)).sum()
                    + picks.stream().mapToDouble(p -> state.value(p, team)).sum();
        }
        void moveTo(String team) {
            players.forEach(player -> player.transferTo(team));
            picks.forEach(pick -> pick.transferTo(team));
        }
        List<TradeRecord.Asset> assets(String owner, String receiver) {
            List<TradeRecord.Asset> assets = new ArrayList<>();
            players.forEach(player -> assets.add(TradeRecord.Asset.player(player, owner, receiver)));
            picks.forEach(pick -> assets.add(TradeRecord.Asset.pick(pick, owner, receiver)));
            return assets;
        }
    }

    public record Selection(List<Long> playerIds, List<Long> pickIds) {
        public Selection {
            if (playerIds == null) playerIds = List.of();
            if (pickIds == null) pickIds = List.of();
        }
        boolean isEmpty() { return playerIds.isEmpty() && pickIds.isEmpty(); }
    }
    public record TradeRequest(String partnerTeam, Selection outgoing, Selection incoming) {
        public TradeRequest {
            if (outgoing == null) outgoing = new Selection(List.of(), List.of());
            if (incoming == null) incoming = new Selection(List.of(), List.of());
        }
    }
    public record Issue(String code, String teamCode, String message) {}
    public record Side(String teamCode, Direction direction, double sentValue, double receivedValue,
                       ClubBudget current, ClubBudget projected) {}
    public record TradePreview(boolean acceptable, LocalDate tradeDeadline, Side first, Side second,
                               List<Issue> issues) {}
    public record TradeResult(TradePreview preview, TradeView trade) {}
    public record TradeView(Long id, LocalDate gameDate, String firstTeam, String secondTeam, boolean automatic,
                            double firstSentValue, double firstReceivedValue, double secondSentValue,
                            double secondReceivedValue, List<TradeRecord.Asset> assets, boolean offseason) {}
    public record TradeOptions(LocalDate gameDate, LocalDate tradeDeadline, boolean open, boolean offseason,
                               TradeClub controlled, TradeClub partner) {}
    public record TradeClub(String teamCode, Direction direction, ClubBudget budget,
                            List<TradePlayer> players, List<TradePick> picks) {}
    public record TradePlayer(GamePlayer.View player, double ownerValue, double partnerValue) {}
    public record TradePick(Long id, int draftYear, int draftRound, String originalTeam, String ownerTeam,
                            boolean unavailable, int projectedPick, double ownerValue, double partnerValue) {}
}
