package com.nbagm.service;

import com.nbagm.entity.GamePick;
import com.nbagm.entity.GamePlayer;
import com.nbagm.entity.SaveGame;
import com.nbagm.entity.SeasonPhase;
import com.nbagm.entity.TradeRecord;
import com.nbagm.repository.TradeRecordRepository;
import com.nbagm.season.SeasonRules;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import java.time.LocalDate;
import java.time.DayOfWeek;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.ToLongFunction;

@Service
@Order(10)
public class AutomaticTradeService implements SeasonEventHandler {
    private static final int LEAGUE_LIMIT = 12;
    private static final int CLUB_LIMIT = 2;
    private static final int COOLDOWN_DAYS = 10;
    private final MarketStateService market;
    private final TradeService trades;
    private final TradeRecordRepository history;

    public AutomaticTradeService(MarketStateService market, TradeService trades, TradeRecordRepository history) {
        this.market = market;
        this.trades = trades;
        this.history = history;
    }

    @Override
    public void onDate(SaveGame save, LocalDate date) {
        var rules = SeasonRules.forYear(save.getSeasonEndYear());
        boolean summer = save.getSeasonPhase() == SeasonPhase.OFFSEASON;
        int pairLimit = summer ? (date.getDayOfWeek() == DayOfWeek.MONDAY ? 16 : 0) : pairsToTry(rules, date);
        if (pairLimit == 0 || !rules.tradesOpen(save.getSeasonPhase(), date)) return;
        var previous = history.findBySaveIdAndSeasonEndYearAndAutomaticTrueOrderByGameDateDescIdDesc(
                save.getId(), save.getSeasonEndYear()).stream().filter(deal -> deal.isOffseason() == summer).toList();
        if (previous.size() >= LEAGUE_LIMIT || previous.stream().anyMatch(deal -> date.equals(deal.getGameDate()))) return;
        var state = market.load(save);
        var clubs = state.clubs().keySet().stream().sorted()
                .filter(team -> !team.equals(save.getTeamCode()) && available(team, date, previous)).toList();
        List<Pair> pairs = new ArrayList<>();
        for (int i = 0; i < clubs.size(); i++) {
            for (int j = i + 1; j < clubs.size(); j++) {
                var pair = new Pair(clubs.get(i), clubs.get(j));
                if (previous.stream().noneMatch(pair::matches)) pairs.add(pair);
            }
        }
        Collections.shuffle(pairs, new Random(save.getId().getLeastSignificantBits() ^ date.toEpochDay()));
        // Trading partners with different goals are more likely to benefit from the same deal.
        pairs.sort(Comparator.comparing(pair -> state.clubs().get(pair.first()).direction()
                == state.clubs().get(pair.second()).direction()));
        Deal best = null;
        for (Pair pair : pairs.stream().limit(pairLimit).toList()) {
            Deal candidate = lookForDeal(state, pair);
            if (candidate != null && (best == null || candidate.score() > best.score())) best = candidate;
        }
        if (best != null) trades.execute(state, best.pair().first(), best.pair().second(),
                best.first().selection(), best.second().selection(), true);
    }

    static int pairsToTry(SeasonRules rules, LocalDate date) {
        long elapsed = ChronoUnit.DAYS.between(rules.openingDay(), date);
        long remaining = ChronoUnit.DAYS.between(date, rules.tradeDeadline());
        if (elapsed <= 0 || remaining < 0) return 0;
        if (remaining <= 14) return remaining % 3 == 0 ? 32 : 0;
        return elapsed % 14 == 0 ? 12 : 0;
    }

    private static boolean available(String team, LocalDate date, List<TradeRecord> trades) {
        int count = 0;
        for (TradeRecord trade : trades) {
            if (!team.equals(trade.getFirstTeam()) && !team.equals(trade.getSecondTeam())) continue;
            if (ChronoUnit.DAYS.between(trade.getGameDate(), date) < COOLDOWN_DAYS) return false;
            count++;
        }
        return count < CLUB_LIMIT;
    }

    private Deal lookForDeal(MarketStateService.State state, Pair pair) {
        var firstBudget = state.clubs().get(pair.first()).budget();
        var secondBudget = state.clubs().get(pair.second()).budget();
        var first = packages(state, pair.first(), pair.second());
        var second = packages(state, pair.second(), pair.first());
        Deal best = null;
        for (OfferBundle a : first) {
            for (OfferBundle b : second) {
                double gainA = b.partnerValue() - a.ownerValue();
                double gainB = a.partnerValue() - b.ownerValue();
                if (gainA + gainB < 1
                        || !TradeService.hasEnoughValue(a.ownerValue(), b.partnerValue(), TradeService.AUTOMATIC_MIN_RETURN)
                        || !TradeService.hasEnoughValue(b.ownerValue(), a.partnerValue(), TradeService.AUTOMATIC_MIN_RETURN)) {
                    continue;
                }
                long salaryChange = b.salary() - a.salary();
                int playerChange = b.selection().playerIds().size() - a.selection().playerIds().size();
                var firstProjected = firstBudget.project(salaryChange, playerChange);
                var secondProjected = secondBudget.project(-salaryChange, -playerChange);
                if (firstProjected.rosterSize() < Math.min(10, firstBudget.rosterSize())
                        || secondProjected.rosterSize() < Math.min(10, secondBudget.rosterSize())
                        || !firstProjected.violations(false).isEmpty() || !secondProjected.violations(false).isEmpty()) continue;
                double relativeA = gainA / a.ownerValue();
                double relativeB = gainB / b.ownerValue();
                double score = 100 * (relativeA + relativeB + Math.min(relativeA, relativeB))
                        - .5 * (a.assetCount() + b.assetCount());
                if (best == null || score > best.score()) best = new Deal(pair, a, b, score);
            }
        }
        return best;
    }

    private static List<OfferBundle> packages(MarketStateService.State state, String owner, String partner) {
        var club = state.clubs().get(owner);
        List<Candidate> players = club.roster().stream().filter(p -> !p.isRetired())
                .map(p -> candidate(p, GamePlayer::getId, state.value(p, owner), state.value(p, partner), p.getSalary()))
                .sorted(Candidate.ORDER).limit(5).toList();
        List<Candidate> picks = club.picks().stream().filter(p -> !p.isUsed() && p.getDraftYear() >= state.save().getSeasonEndYear())
                .map(p -> candidate(p, GamePick::getId, state.value(p, owner), state.value(p, partner), 0))
                .sorted(Candidate.ORDER).limit(3).toList();
        List<OfferBundle> result = new ArrayList<>();
        for (AssetGroup playerGroup : groups(players)) {
            for (AssetGroup pickGroup : groups(picks)) {
                if (playerGroup.ids().isEmpty() && pickGroup.ids().isEmpty()) continue;
                var selection = new TradeService.Selection(playerGroup.ids(), pickGroup.ids());
                result.add(new OfferBundle(selection, playerGroup.salary(),
                        playerGroup.ownerValue() + pickGroup.ownerValue(),
                        playerGroup.partnerValue() + pickGroup.partnerValue()));
            }
        }
        return result;
    }

    private static <T> Candidate candidate(T asset, ToLongFunction<T> id, double own, double other, long salary) {
        return new Candidate(id.applyAsLong(asset), own, other, salary);
    }

    private static List<AssetGroup> groups(List<Candidate> candidates) {
        List<AssetGroup> groups = new ArrayList<>();
        groups.add(new AssetGroup(List.of(), 0, 0, 0));
        for (int i = 0; i < candidates.size(); i++) {
            Candidate first = candidates.get(i);
            groups.add(new AssetGroup(List.of(first.id()), first.ownerValue(), first.partnerValue(), first.salary()));
            for (int j = i + 1; j < candidates.size(); j++) {
                Candidate second = candidates.get(j);
                groups.add(new AssetGroup(List.of(first.id(), second.id()), first.ownerValue() + second.ownerValue(),
                        first.partnerValue() + second.partnerValue(), first.salary() + second.salary()));
            }
        }
        return groups;
    }

    private record Pair(String first, String second) {
        boolean matches(TradeRecord trade) {
            return first.equals(trade.getFirstTeam()) && second.equals(trade.getSecondTeam())
                    || second.equals(trade.getFirstTeam()) && first.equals(trade.getSecondTeam());
        }
    }
    private record Candidate(long id, double ownerValue, double partnerValue, long salary) {
        static final Comparator<Candidate> ORDER = Comparator.comparingDouble(
                (Candidate asset) -> asset.partnerValue() - asset.ownerValue()).reversed().thenComparingLong(Candidate::id);
    }
    private record AssetGroup(List<Long> ids, double ownerValue, double partnerValue, long salary) {}
    private record OfferBundle(TradeService.Selection selection, long salary, double ownerValue, double partnerValue) {
        int assetCount() { return selection.playerIds().size() + selection.pickIds().size(); }
    }
    private record Deal(Pair pair, OfferBundle first, OfferBundle second, double score) {}
}
