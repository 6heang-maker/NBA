package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.ContractTerms;
import com.nbagm.market.FreeAgencyRules;
import com.nbagm.market.TradeValues;
import com.nbagm.market.TradeValues.Direction;
import com.nbagm.repository.*;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class MarketStateService {
    private final SaveGameRepository saves;
    private final TeamRepository teams;
    private final GamePlayerRepository players;
    private final GamePickRepository picks;
    private final GameMatchRepository matches;
    private final FreeAgentOfferRepository offers;

    public MarketStateService(SaveGameRepository saves, TeamRepository teams, GamePlayerRepository players,
                              GamePickRepository picks, GameMatchRepository matches, FreeAgentOfferRepository offers) {
        this.saves = saves;
        this.teams = teams;
        this.players = players;
        this.picks = picks;
        this.matches = matches;
        this.offers = offers;
    }

    SaveGame owned(String key, UUID saveId) {
        return saves.findByIdAndOwnerHash(saveId, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "저장을 찾을 수 없습니다."));
    }

    SaveGame locked(String key, UUID saveId) {
        SaveGame save = saves.findOwnedForUpdate(saveId, GameService.ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "저장을 찾을 수 없습니다."));
        GameService.requirePlaying(save);
        return save;
    }

    @Transactional(readOnly = true)
    public FinanceView finances(String key, UUID saveId) {
        SaveGame save = owned(key, saveId);
        FinanceState state = finance(save);
        List<TeamBudget> budgets = state.budgets().entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> new TeamBudget(entry.getKey(), entry.getValue(), state.future().get(entry.getKey()))).toList();
        var held = picks.findBySaveIdOrderById(saveId).stream()
                .filter(pick -> !pick.isUsed() && save.getTeamCode().equals(pick.getOwnerTeam()))
                .map(pick -> new HeldPick(pick.getDraftYear(), pick.getDraftRound(), pick.getOriginalTeam(), pick.getPickNumber()))
                .toList();
        return new FinanceView(save.rosterSeasonEndYear(), save.getTeamCode(), budgets,
                state.rosters().forTeam(save.getTeamCode()).stream()
                        .map(player -> new ContractView(player.view(), player.remainingYears(save.rosterSeasonEndYear()),
                                Math.max(player.getSalary(), FreeAgencyRules.minimumAnnualSalary(player))))
                        .toList(), held);
    }

    Rosters rosters(SaveGame save) {
        Map<Long, GamePlayer> all = index(players.findBySaveIdOrderById(save.getId()), GamePlayer::getId);
        Map<String, List<GamePlayer>> byTeam = all.values().stream().filter(player -> player.getTeamCode() != null)
                .collect(Collectors.groupingBy(GamePlayer::getTeamCode));
        return new Rosters(all, byTeam);
    }

    FinanceState finance(SaveGame save) {
        return finance(save, teams.findAll());
    }

    private FinanceState finance(SaveGame save, List<Team> league) {
        Rosters rosters = rosters(save);
        int year = save.rosterSeasonEndYear();
        long cap = SeasonRules.forYear(year).salaryCap();
        var pending = offers.findByContestSaveIdAndStatus(save.getId(), FreeAgentOffer.Status.ACTIVE);
        Map<String, List<FreeAgentOffer>> byTeam = pending.stream().collect(Collectors.groupingBy(FreeAgentOffer::getTeamCode));
        Map<String, ClubBudget> budgets = new HashMap<>();
        Map<String, List<FutureBudget>> future = new HashMap<>();
        for (Team team : league) {
            String code = team.getCode();
            List<GamePlayer> roster = rosters.forTeam(code);
            List<FreeAgentOffer> proposals = byTeam.getOrDefault(code, List.of());
            budgets.put(code, new ClubBudget(cap, roster.stream().mapToLong(GamePlayer::getSalary).sum(),
                    proposals.stream().mapToLong(FreeAgentOffer::getAnnualSalary).sum(), roster.size(), proposals.size()));
            List<FutureBudget> projections = new ArrayList<>();
            for (int next = year + 1; next <= year + 4; next++) {
                int season = next;
                long total = roster.stream().mapToLong(player -> player.salaryInSeason(season)).sum()
                        + proposals.stream().mapToLong(offer -> offer.salaryInSeason(season)).sum();
                projections.add(new FutureBudget(next, total, SeasonRules.planningCap(next) - total));
            }
            future.put(code, List.copyOf(projections));
        }
        return new FinanceState(rosters, budgets, future);
    }

    static boolean requireMinimum(SaveGame save) { return save.getSeasonPhase() != SeasonPhase.OFFSEASON; }

    static void requireLegal(SaveGame save, ClubBudget budget) {
        var violations = budget.violations(requireMinimum(save));
        if (!violations.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, violations.getFirst().message());
        }
    }

    static void requireTerms(ContractTerms terms) {
        if (terms == null || !terms.isValid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "연봉은 양의 정수 달러, 기간은 1~4년으로 입력하세요.");
        }
    }

    State load(SaveGame save) {
        List<Team> league = teams.findAll();
        FinanceState finance = finance(save, league);
        Rosters rosters = finance.rosters();
        Map<Long, GamePick> allPicks = index(picks.findBySaveIdOrderById(save.getId()), GamePick::getId);
        Map<String, List<GamePick>> teamPicks = allPicks.values().stream()
                .collect(Collectors.groupingBy(GamePick::getOwnerTeam));
        Map<String, Record> records = new HashMap<>();
        for (GameMatch match : matches.findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAsc(
                save.getId(), save.getSeasonEndYear(), MatchType.REGULAR_SEASON)) {
            if (match.getGameDate().isAfter(save.getGameDate())) continue;
            boolean homeWin = match.getHomeScore() > match.getAwayScore();
            records.computeIfAbsent(match.getHomeTeamCode(), ignored -> new Record()).record(homeWin);
            records.computeIfAbsent(match.getAwayTeamCode(), ignored -> new Record()).record(!homeWin);
        }

        Map<String, Double> strengths = new HashMap<>();
        for (Team team : league) {
            double strength = rosters.forTeam(team.getCode()).stream().mapToInt(p -> p.getRatings().overall())
                    .boxed().sorted(Comparator.reverseOrder()).limit(8).mapToInt(Integer::intValue)
                    .average().orElse(50);
            strengths.put(team.getCode(), strength);
        }
        double averageStrength = strengths.values().stream().mapToDouble(Double::doubleValue).average().orElse(65);
        Map<String, Double> forecasts = new HashMap<>();
        league.forEach(team -> {
            String code = team.getCode();
            Record record = records.getOrDefault(code, new Record());
            double prior = Math.clamp(.5 + (strengths.get(code) - averageStrength) * .035, .20, .80);
            double weight = Math.min(1, record.games / 30.0);
            forecasts.put(code, (1 - weight) * prior + weight * record.winRate());
        });
        Comparator<Team> worstFirst = Comparator.comparingDouble((Team team) -> forecasts.get(team.getCode()))
                .thenComparingDouble(team -> strengths.get(team.getCode())).thenComparing(Team::getCode);
        Map<String, Integer> draftRanks = new HashMap<>();
        List<Team> ranked = league.stream().sorted(worstFirst).toList();
        for (int i = 0; i < ranked.size(); i++) draftRanks.put(ranked.get(i).getCode(), i + 1);

        Map<String, Club> clubs = new LinkedHashMap<>();
        for (String conference : List.of("EAST", "WEST")) {
            List<Team> conferenceRank = league.stream().filter(team -> team.getConference().equals(conference))
                    .sorted(worstFirst.reversed()).toList();
            for (int i = 0; i < conferenceRank.size(); i++) {
                String code = conferenceRank.get(i).getCode();
                List<GamePlayer> roster = rosters.forTeam(code);
                List<GamePick> assets = teamPicks.getOrDefault(code, List.of());
                ClubBudget budget = finance.budgets().get(code);
                Direction direction = direction(i + 1, strengths.get(code) - averageStrength,
                        roster, assets, records.getOrDefault(code, new Record()), save.getSeasonEndYear(), budget);
                clubs.put(code, new Club(roster, assets, budget, direction, finance.future().get(code)));
            }
        }
        return new State(save, rosters.all(), allPicks, clubs, draftRanks);
    }

    private static Direction direction(int conferenceRank, double strengthEdge, List<GamePlayer> roster,
                                       List<GamePick> picks, Record record, int year, ClubBudget budget) {
        int score = conferenceRank <= 5 ? 2 : conferenceRank >= 10 ? -2 : 0;
        if (record.games >= 8) {
            if (record.winRate() >= .60) score++;
            if (record.winRate() <= .40) score--;
        }
        if (strengthEdge >= 2) score++;
        if (strengthEdge <= -2) score--;
        if (conferenceRank <= 8 && budget.capRoom() >= 8_000_000) score++;
        if (roster.stream().mapToInt(GamePlayer::getAge).average().orElse(25) >= 27) score++;
        long prospects = roster.stream().filter(p -> p.getAge() <= 23
                && p.getRatings().potential() >= p.getRatings().overall() + 6).count();
        long futureFirsts = picks.stream().filter(p -> !p.isUsed() && p.getDraftRound() == 1
                && p.getDraftYear() >= year).count();
        if (prospects >= 4 && futureFirsts >= 2) score--;
        return score >= 2 ? Direction.CONTEND : score <= -2 ? Direction.REBUILD : Direction.BALANCED;
    }

    private static <T> Map<Long, T> index(List<T> items, Function<T, Long> key) {
        return items.stream().collect(Collectors.toMap(key, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    record Rosters(Map<Long, GamePlayer> all, Map<String, List<GamePlayer>> byTeam) {
        List<GamePlayer> forTeam(String code) { return byTeam.getOrDefault(code, List.of()); }
    }
    record FinanceState(Rosters rosters, Map<String, ClubBudget> budgets, Map<String, List<FutureBudget>> future) {
        long futureTermRoom(String team, int startYear, int years, FreeAgentOffer replacing) {
            return future.get(team).stream()
                    .filter(estimate -> estimate.seasonEndYear() >= startYear && estimate.seasonEndYear() < startYear + years)
                    .mapToLong(estimate -> estimate.capRoom() + (replacing == null || !replacing.isActive()
                            ? 0 : replacing.salaryInSeason(estimate.seasonEndYear())))
                    .min().orElse(Long.MAX_VALUE);
        }
    }
    record Club(List<GamePlayer> roster, List<GamePick> picks, ClubBudget budget, Direction direction,
                List<FutureBudget> future) {}
    record State(SaveGame save, Map<Long, GamePlayer> players, Map<Long, GamePick> picks,
                 Map<String, Club> clubs, Map<String, Integer> draftRanks) {
        double value(GamePlayer player, String team) {
            Club club = clubs.get(team);
            return TradeValues.player(player, club.roster(), club.direction(), save.rosterSeasonEndYear());
        }
        int projectedPick(GamePick pick) {
            return TradeValues.projectedPick(pick, draftRanks.get(pick.getOriginalTeam()));
        }
        double value(GamePick pick, String team) {
            return TradeValues.pick(pick, projectedPick(pick), save.getGameDate(), clubs.get(team).direction());
        }
    }

    private static final class Record {
        private int games;
        private int wins;
        private void record(boolean win) { games++; if (win) wins++; }
        private double winRate() { return games == 0 ? .5 : wins / (double) games; }
    }

    public record FinanceView(int seasonEndYear, String controlledTeam, List<TeamBudget> teams,
                              List<ContractView> roster, List<HeldPick> ownedPicks) {}
    public record HeldPick(int year, int round, String originalTeam, Integer number) {}
    public record TeamBudget(String teamCode, ClubBudget budget, List<FutureBudget> future) {}
    public record FutureBudget(int seasonEndYear, long committedPayroll, long capRoom) {}
    public record ContractView(GamePlayer.View player, int remainingYears, long minimumRenewalSalary) {}
}
