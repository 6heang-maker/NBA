package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.entity.FreeAgentOffer.Status;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.ContractTerms;
import com.nbagm.market.FreeAgencyRules;
import com.nbagm.market.TradeValues;
import com.nbagm.repository.*;
import com.nbagm.season.SeasonRules;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@Order(20)
public class FreeAgencyService implements SeasonEventHandler {
    private final MarketStateService market;
    private final GamePlayerRepository players;
    private final FreeAgentContestRepository contests;
    private final FreeAgentOfferRepository offers;
    private final ContractActivityRepository activity;
    private final LineupService lineups;
    private final OffseasonRepository offseasons;

    public FreeAgencyService(MarketStateService market, GamePlayerRepository players, FreeAgentContestRepository contests,
                             FreeAgentOfferRepository offers, ContractActivityRepository activity, LineupService lineups,
                             OffseasonRepository offseasons) {
        this.market = market;
        this.players = players;
        this.contests = contests;
        this.offers = offers;
        this.activity = activity;
        this.lineups = lineups;
        this.offseasons = offseasons;
    }

    @Transactional(readOnly = true)
    public MarketView board(String key, UUID saveId, String position, AgentSort sort, String search) {
        var save = market.owned(key, saveId);
        var finance = market.finance(save);
        var contestList = contests.findBySaveIdOrderByOpenedOnDescIdDesc(saveId);
        var bids = offers.findByContestSaveIdOrderByIdAsc(saveId).stream()
                .collect(Collectors.groupingBy(offer -> offer.getContest().getId()));
        Map<Long, ContestView> open = new HashMap<>();
        List<ContestView> completed = new ArrayList<>();
        for (FreeAgentContest contest : contestList) {
            ContestView view = view(contest, bids.getOrDefault(contest.getId(), List.of()));
            if (contest.getResolvedOn() == null) open.put(view.playerId(), view);
            else completed.add(view);
        }
        String needle = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        Comparator<GamePlayer> order = switch (sort) {
            case OVERALL -> Comparator.comparingInt((GamePlayer p) -> p.getRatings().overall()).reversed();
            case POTENTIAL -> Comparator.comparingInt((GamePlayer p) -> p.getRatings().potential()).reversed();
            case AGE -> Comparator.comparingInt(GamePlayer::getAge);
            case SALARY -> Comparator.comparingLong(FreeAgencyRules::minimumAnnualSalary);
            case NAME -> Comparator.comparing(GamePlayer::getName);
        };
        var available = finance.rosters().all().values().stream().filter(GamePlayer::isFreeAgent)
                .filter(player -> position == null || position.isBlank() || player.getPosition().equals(position))
                .filter(player -> player.getName().toLowerCase(Locale.ROOT).contains(needle))
                .sorted(order.thenComparing(GamePlayer::getId))
                .map(player -> new Agent(player.view(), FreeAgencyRules.minimumAnnualSalary(player), open.get(player.getId())))
                .toList();
        return new MarketView(save.getGameDate(), finance.budgets().get(save.getTeamCode()), available, completed, marketOpen(save));
    }

    @Transactional
    public ContestView offer(String key, UUID saveId, Long playerId, ContractTerms terms) {
        var save = market.locked(key, saveId);
        if (!marketOpen(save)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "드래프트가 끝난 뒤 오프시즌 FA 제안을 시작할 수 있습니다.");
        }
        MarketStateService.requireTerms(terms);
        var finance = market.finance(save);
        GamePlayer player = finance.rosters().all().get(playerId);
        if (player == null || !player.isFreeAgent()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "영입할 수 있는 FA 선수를 찾을 수 없습니다.");
        }
        if (terms.annualSalary() < FreeAgencyRules.minimumAnnualSalary(player)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "선수의 최소 희망 연봉을 충족해야 합니다.");
        }

        FreeAgentContest contest = currentContest(saveId, playerId);
        List<FreeAgentOffer> current = contest == null ? List.of() : offers.findByContestIdOrderByTeamCodeAsc(contest.getId());
        String team = save.getTeamCode();
        FreeAgentOffer own = current.stream().filter(bid -> bid.getTeamCode().equals(team)).findFirst().orElse(null);
        if (contest != null) requireOpen(save, contest);
        ClubBudget budget = finance.budgets().get(team);
        if (terms.annualSalary() > budget.salaryCap()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, ClubBudget.Violation.HARD_CAP.message());
        }
        MarketStateService.requireLegal(save, withoutOffer(budget, own).reserve(terms.annualSalary(), 1));
        if (terms.annualSalary() > finance.futureTermRoom(team, save.rosterSeasonEndYear(), terms.years(), own)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "계약 기간 중 확정 연봉과 예약 연봉이 하드캡을 초과합니다.");
        }

        FreeAgentContest active = storeOffer(save, player, team, terms, contest, own);
        return view(active, offers.findByContestIdOrderByTeamCodeAsc(active.getId()));
    }

    @Transactional
    public ContestView cancel(String key, UUID saveId, Long playerId) {
        var save = market.locked(key, saveId);
        FreeAgentContest contest = currentContest(saveId, playerId);
        if (contest == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "진행 중인 계약 경쟁이 없습니다.");
        requireOpen(save, contest);
        var current = offers.findByContestIdOrderByTeamCodeAsc(contest.getId());
        var own = current.stream().filter(bid -> bid.getTeamCode().equals(save.getTeamCode()) && bid.isActive())
                .findFirst().orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "취소할 계약 제안이 없습니다."));
        own.finish(Status.CANCELLED, null);
        return view(contest, current);
    }

    @Override
    public void onDate(SaveGame save, LocalDate date) {
        onPreparationDate(save, date);
        long elapsed = ChronoUnit.DAYS.between(SeasonRules.forYear(save.getSeasonEndYear()).openingDay(), date);
        if (elapsed > 0 && elapsed % 2 == 1 && marketOpen(save)) automatedOffers(save, false);
    }

    @Override
    public void onPreparationDate(SaveGame save, LocalDate date) {
        for (FreeAgentContest contest : contests.findBySaveIdAndResolvedOnIsNullAndClosesOnLessThanEqualOrderByClosesOnAscIdAsc(
                save.getId(), date)) {
            settle(save, contest);
        }
    }

    @Override
    public void onGameFinished(SaveGame save) {
        for (var offer : offers.findByContestSaveIdAndStatus(save.getId(), Status.ACTIVE)) {
            offer.finish(Status.CANCELLED, "게임이 종료되었습니다.");
        }
        for (var contest : contests.findBySaveIdAndResolvedOnIsNull(save.getId())) contest.resolve(save.getGameDate(), null);
    }

    private void settle(SaveGame save, FreeAgentContest contest) {
        var active = offers.findByContestIdOrderByTeamCodeAsc(contest.getId()).stream().filter(FreeAgentOffer::isActive)
                .sorted(FreeAgencyRules.BY_PLAYER_PREFERENCE).toList();
        if (active.isEmpty()) {
            contest.resolve(save.getGameDate(), null);
            return;
        }
        var finance = market.finance(save);
        GamePlayer player = contest.getPlayer();
        FreeAgentOffer winner = null;
        for (FreeAgentOffer offer : active) {
            String rejection = signingProblem(save, player, offer, finance);
            if (rejection != null) {
                offer.finish(Status.REJECTED, rejection);
            } else if (winner == null) {
                winner = offer;
                offer.finish(Status.WON, null);
            } else {
                offer.finish(Status.LOST, null);
            }
        }
        String team = winner == null ? null : winner.getTeamCode();
        if (winner != null) {
            int endYear = winner.startYear() + winner.getContractYears() - 1;
            player.signWith(team, winner.getAnnualSalary(), endYear);
            List<GamePlayer> roster = new ArrayList<>(finance.rosters().forTeam(team));
            roster.add(player);
            lineups.ensureConfigured(save, team, roster);
            activity.save(new ContractActivity(save, ContractActivity.Kind.SIGNING, player, team,
                    winner.getAnnualSalary(), endYear));
        }
        contest.resolve(save.getGameDate(), team);
    }

    private static String signingProblem(SaveGame save, GamePlayer player, FreeAgentOffer offer,
                                         MarketStateService.FinanceState finance) {
        if (!player.isFreeAgent()) return "선수가 FA 시장에서 나갔습니다.";
        var terms = new ContractTerms(offer.getAnnualSalary(), offer.getContractYears());
        if (!terms.isValid() || terms.annualSalary() < FreeAgencyRules.minimumAnnualSalary(player)) {
            return "계약 조건이 선수의 요구를 충족하지 않습니다.";
        }
        ClubBudget budget = finance.budgets().get(offer.getTeamCode());
        if (budget == null || offer.startYear() != save.rosterSeasonEndYear()) return "구단 또는 계약 시즌을 확인할 수 없습니다.";
        if (terms.annualSalary() > finance.futureTermRoom(offer.getTeamCode(), offer.startYear(), terms.years(), offer)) {
            return "계약 기간 중 연봉이 하드캡을 초과합니다.";
        }
        var problems = withoutOffer(budget, offer).project(terms.annualSalary(), 1)
                .violations(MarketStateService.requireMinimum(save));
        return problems.isEmpty() ? null : problems.getFirst().message();
    }

    void automatedOffers(SaveGame save, boolean controlledOnly) {
        boolean summer = save.getSeasonPhase() == SeasonPhase.OFFSEASON;
        var candidates = summer ? List.<String>of()
                : players.findClubsWithRosterRoom(save.getId(), save.getTeamCode(), ClubBudget.MAX_ROSTER);
        if (!summer && candidates.isEmpty()) return;
        var finance = market.finance(save);
        boolean shortages = summer && finance.budgets().values().stream()
                .anyMatch(budget -> budget.rosterSize() + budget.reservedSlots() < 10);
        List<String> teams = summer ? finance.budgets().keySet().stream()
                .filter(team -> team.equals(save.getTeamCode()) == controlledOnly)
                .sorted(Comparator.comparingInt((String team) -> finance.budgets().get(team).rosterSize())
                        .thenComparing(Comparator.naturalOrder())).toList() : candidates;
        var open = contests.findBySaveIdAndResolvedOnIsNull(save.getId()).stream().collect(Collectors.toMap(
                contest -> contest.getPlayer().getId(), contest -> contest));
        var active = offers.findByContestSaveIdAndStatus(save.getId(), Status.ACTIVE).stream()
                .collect(Collectors.groupingBy(offer -> offer.getContest().getId(),
                        Collectors.mapping(FreeAgentOffer::getTeamCode, Collectors.toSet())));
        var freeAgents = finance.rosters().all().values().stream().filter(GamePlayer::isFreeAgent).toList();
        for (String team : teams) {
            ClubBudget budget = finance.budgets().get(team);
            int target = !summer ? 15 : shortages || controlledOnly ? 10 : 13;
            if (budget.openSlots() <= 0 || budget.rosterSize() + budget.reservedSlots() >= target) continue;
            var roster = finance.rosters().forTeam(team);
            var best = bestCandidate(save, team, roster, budget, finance, freeAgents, open, active);
            if (best == null) continue;
            var existing = open.get(best.player().getId());
            var contest = storeOffer(save, best.player(), team, best.terms(), existing, null);
            open.put(best.player().getId(), contest);
            active.computeIfAbsent(contest.getId(), ignored -> new HashSet<>()).add(team);
        }
    }

    int prepareOffers(SaveGame save, Map<String, Integer> targets) {
        var finance = market.finance(save);
        var contested = contests.findBySaveIdAndResolvedOnIsNull(save.getId()).stream()
                .map(contest -> contest.getPlayer().getId()).collect(Collectors.toSet());
        int userReserve = targets.containsKey(save.getTeamCode()) ? 0
                : slotsNeeded(finance.budgets().get(save.getTeamCode()), ClubBudget.MIN_ROSTER);
        var plan = planOpeningOffers(finance, targets, contested, userReserve);
        for (var offer : plan) {
            storeOffer(save, offer.player(), offer.team(), new ContractTerms(offer.salary(), 1), null, null);
        }
        return plan.size();
    }

    static List<OpeningOffer> planOpeningOffers(MarketStateService.FinanceState finance, Map<String, Integer> targets,
                                                Set<Long> contested, int userReserve) {
        var budgets = new HashMap<>(finance.budgets());
        var rosters = new HashMap<String, List<GamePlayer>>();
        targets.keySet().forEach(team -> rosters.put(team, new ArrayList<>(finance.rosters().forTeam(team))));
        var available = finance.rosters().all().values().stream().filter(GamePlayer::isFreeAgent)
                .filter(player -> !player.getEntryType().equals("REPLACEMENT") && !contested.contains(player.getId()))
                .collect(Collectors.toCollection(ArrayList::new));
        var teams = targets.keySet().stream().sorted(Comparator
                .comparingLong((String team) -> budgets.get(team).capRoom()
                        - slotsNeeded(budgets.get(team), ClubBudget.MIN_ROSTER) * FreeAgencyRules.MIN_ANNUAL_SALARY)
                .thenComparing(Comparator.naturalOrder())).toList();
        var plan = new ArrayList<OpeningOffer>();
        for (boolean minimum : new boolean[]{true, false}) {
            for (String team : teams) {
                var budget = budgets.get(team);
                int target = minimum ? ClubBudget.MIN_ROSTER : targets.get(team);
                var roster = rosters.get(team);
                Comparator<GamePlayer> need = Comparator.comparingDouble((GamePlayer p) ->
                        TradeValues.positionNeed(roster, p.getPosition(), null)).reversed();
                Comparator<GamePlayer> rating = Comparator.comparingInt((GamePlayer p) -> p.getRatings().overall()).reversed();
                Comparator<GamePlayer> order = minimum
                        ? Comparator.comparingLong(FreeAgencyRules::minimumAnnualSalary).thenComparing(need).thenComparing(rating)
                        : need.thenComparing(rating);
                while (slotsNeeded(budget, target) > 0 && budget.openSlots() > 0
                        && available.size() > (minimum ? 0 : userReserve)) {
                    int needed = slotsNeeded(budget, target);
                    long availableSalary = budget.capRoom() - (minimum ? (needed - 1) * FreeAgencyRules.MIN_ANNUAL_SALARY : 0);
                    var player = available.stream().filter(p -> FreeAgencyRules.minimumAnnualSalary(p) <= availableSalary)
                            .min(order.thenComparing(GamePlayer::getId)).orElse(null);
                    if (player == null) break;
                    long salary = FreeAgencyRules.minimumAnnualSalary(player);
                    plan.add(new OpeningOffer(team, player, salary));
                    budget = budget.reserve(salary, 1);
                    roster.add(player);
                    available.remove(player);
                }
                budgets.put(team, budget);
            }
        }
        return plan;
    }

    private static int slotsNeeded(ClubBudget budget, int target) {
        return Math.max(0, target - budget.rosterSize() - budget.reservedSlots());
    }

    record OpeningOffer(String team, GamePlayer player, long salary) {}

    private static Candidate bestCandidate(SaveGame save, String team, List<GamePlayer> roster, ClubBudget budget,
                                           MarketStateService.FinanceState finance,
                                           List<GamePlayer> freeAgents, Map<Long, FreeAgentContest> open,
                                           Map<Long, Set<String>> active) {
        Candidate best = null;
        for (GamePlayer player : freeAgents) {
            long minimum = FreeAgencyRules.minimumAnnualSalary(player);
            if (minimum > budget.capRoom()) continue;
            var contest = open.get(player.getId());
            if (save.getSeasonPhase() == SeasonPhase.COMPLETE && contest == null) continue;
            if (contest != null && active.getOrDefault(contest.getId(), Set.of()).contains(team)) continue;
            double need = TradeValues.positionNeed(roster, player.getPosition(), null);
            int overall = player.getRatings().overall();
            int upside = Math.max(0, player.getRatings().potential() - overall);
            int age = player.getAge();
            int bids = contest == null ? 0 : active.getOrDefault(contest.getId(), Set.of()).size();
            double competition = save.getSeasonPhase() == SeasonPhase.OFFSEASON && budget.rosterSize() < 10
                    ? -8 * bids : contest == null ? 0 : 16;
            double interest = overall + .55 * upside + 11 * need + .8 * Math.max(0, 26 - age) + competition;
            int years = age >= 30 ? 1 : age <= 24 && upside >= 6 ? 4 : age <= 27 ? 3 : 2;
            long room = Math.min(budget.capRoom(), finance.futureTermRoom(team, save.rosterSeasonEndYear(), years, null));
            if (room < minimum) {
                years = 1;
                room = budget.capRoom();
            }
            long salary = Math.min(room, minimum + 60_000 + Math.round(340_000 * need) + 25_000L * upside);
            if (!budget.reserve(salary, 1).violations(MarketStateService.requireMinimum(save)).isEmpty()) continue;
            if (best == null || interest > best.interest()) {
                best = new Candidate(player, new ContractTerms(salary, years), interest);
            }
        }
        return best;
    }

    private FreeAgentContest storeOffer(SaveGame save, GamePlayer player, String team, ContractTerms terms,
                                        FreeAgentContest contest, FreeAgentOffer previous) {
        LocalDate date = save.getGameDate();
        if (contest == null) {
            contest = contests.save(new FreeAgentContest(save, player, date, date.plusDays(FreeAgencyRules.OFFER_PERIOD_DAYS)));
        }
        if (previous == null) offers.save(new FreeAgentOffer(contest, team, terms.annualSalary(), terms.years(), date,
                save.rosterSeasonEndYear()));
        else previous.propose(terms.annualSalary(), terms.years(), date);
        return contest;
    }

    private FreeAgentContest currentContest(UUID saveId, Long playerId) {
        return contests.findBySaveIdAndPlayerIdAndResolvedOnIsNull(saveId, playerId).orElse(null);
    }

    boolean marketOpen(SaveGame save) {
        if (save.isFinished()) return false;
        if (save.getSeasonPhase() != SeasonPhase.OFFSEASON) return true;
        return offseasons.findBySaveIdAndCompletedYear(save.getId(), save.getSeasonEndYear())
                .map(offseason -> offseason.getDraftEndedOn() != null).orElse(false);
    }

    LocalDate latestOpenDate(SaveGame save) {
        return contests.findBySaveIdAndResolvedOnIsNull(save.getId()).stream()
                .map(FreeAgentContest::getClosesOn).max(LocalDate::compareTo).orElse(save.getGameDate());
    }

    private static void requireOpen(SaveGame save, FreeAgentContest contest) {
        if (!save.getGameDate().isBefore(contest.getClosesOn())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "계약 경쟁이 마감되었습니다.");
        }
    }

    private static ClubBudget withoutOffer(ClubBudget budget, FreeAgentOffer offer) {
        return offer != null && offer.isActive() ? budget.reserve(-offer.getAnnualSalary(), -1) : budget;
    }

    private static ContestView view(FreeAgentContest contest, List<FreeAgentOffer> offers) {
        return new ContestView(contest.getId(), contest.getPlayer().getId(), contest.getPlayer().getName(),
                contest.getOpenedOn(), contest.getClosesOn(), contest.getResolvedOn(), contest.getWinnerTeam(),
                offers.stream().sorted(FreeAgencyRules.BY_PLAYER_PREFERENCE).map(offer -> new OfferView(
                        offer.getTeamCode(), offer.getAnnualSalary(), offer.getContractYears(), offer.getProposedOn(),
                        offer.getStatus(), offer.getDecisionReason(),
                        FreeAgencyRules.score(offer.getAnnualSalary(), offer.getContractYears()))).toList());
    }

    private record Candidate(GamePlayer player, ContractTerms terms, double interest) {}
    public enum AgentSort { OVERALL, POTENTIAL, AGE, SALARY, NAME }
    public record MarketView(LocalDate gameDate, ClubBudget budget, List<Agent> players, List<ContestView> results,
                             boolean acceptingOffers) {}
    public record Agent(GamePlayer.View player, long minimumSalary, ContestView contest) {}
    public record ContestView(Long id, Long playerId, String playerName, LocalDate openedOn, LocalDate closesOn,
                              LocalDate resolvedOn, String winnerTeam, List<OfferView> offers) {}
    public record OfferView(String teamCode, long annualSalary, int years, LocalDate proposedOn, Status status,
                            String decisionReason, long score) {}
}
