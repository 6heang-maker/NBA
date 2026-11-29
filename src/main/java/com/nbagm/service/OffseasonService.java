package com.nbagm.service;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.*;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.FreeAgencyRules;
import com.nbagm.repository.*;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

@Service
public class OffseasonService {
    private static final int CPU_TARGET_ROSTER = 13;
    private static final List<String> POSITIONS = List.of("PG", "SG", "SF", "PF", "C");
    private final MarketStateService market;
    private final OffseasonRepository offseasons;
    private final PlayoffSeriesRepository finals;
    private final RookieRightRepository rights;
    private final SeasonService seasons;
    private final SeasonInitializer initializer;
    private final PlayerDevelopmentService development;
    private final LineupService lineups;
    private final FreeAgencyService freeAgency;
    private final RookieContractService rookieContracts;
    private final ContractActivityRepository activity;
    private final PlayerRepository catalog;
    private final GamePlayerRepository players;

    public OffseasonService(MarketStateService market, OffseasonRepository offseasons, PlayoffSeriesRepository finals,
                            RookieRightRepository rights, SeasonService seasons, SeasonInitializer initializer,
                            PlayerDevelopmentService development, LineupService lineups, FreeAgencyService freeAgency,
                            RookieContractService rookieContracts, ContractActivityRepository activity,
                            PlayerRepository catalog, GamePlayerRepository players) {
        this.market = market;
        this.offseasons = offseasons;
        this.finals = finals;
        this.rights = rights;
        this.seasons = seasons;
        this.initializer = initializer;
        this.development = development;
        this.lineups = lineups;
        this.freeAgency = freeAgency;
        this.rookieContracts = rookieContracts;
        this.activity = activity;
        this.catalog = catalog;
        this.players = players;
    }

    @Transactional(readOnly = true)
    public Dashboard dashboard(String key, UUID id) {
        SaveGame save = market.owned(key, id);
        return dashboard(save);
    }

    @Transactional
    public Dashboard begin(String key, UUID id) {
        SaveGame save = market.locked(key, id);
        if (save.getSeasonPhase() == SeasonPhase.OFFSEASON) return dashboard(save);
        if (save.getSeasonPhase() != SeasonPhase.COMPLETE) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "NBA 파이널을 마친 뒤 오프시즌을 시작할 수 있습니다.");
        }
        int year = save.getSeasonEndYear();
        LocalDate draftDay = SeasonRules.forYear(year).draftDay();
        if (draftDay == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "이 저장의 마지막 지원 시즌입니다.");
        var series = finals.inRound(id, year, PlayoffRound.NBA_FINAL).stream().filter(PlayoffSeries::isComplete).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "완료된 파이널을 찾을 수 없습니다."));

        // Finish any proposals still funded by the old season before switching the budget.
        seasons.advanceClock(save, freeAgency.latestOpenDate(save));
        LocalDate endedOn = series.getStartDate().plusDays((series.gamesPlayed() - 1L) * 2);
        Offseason offseason = offseasons.save(new Offseason(save, series.getWinnerTeam(), endedOn, draftDay));
        development.apply(save, offseason);
        save.setSeasonPhase(SeasonPhase.OFFSEASON);
        return dashboard(save);
    }

    @Transactional(readOnly = true)
    public List<PlayerDevelopmentService.DevelopmentView> progress(String key, UUID id, int year) {
        market.owned(key, id);
        return development.report(offseasons.findBySaveIdAndCompletedYear(id, year)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "해당 오프시즌 기록이 없습니다.")));
    }

    @Transactional(readOnly = true)
    public Entrants entrants(String key, UUID id, int year) {
        SaveGame save = market.owned(key, id);
        Offseason offseason = offseasons.findBySaveIdAndCompletedYear(id, year)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "해당 오프시즌 기록이 없습니다."));
        Set<Long> drafted = rights.findByOffseasonIdOrderByPickNumber(offseason.getId()).stream()
                .map(right -> right.getPlayer().getId()).collect(Collectors.toSet());
        var pool = market.rosters(save).all().values();
        var undrafted = pool.stream().filter(player -> player.getEntryType().equals("DRAFT") && player.getEntryYear() == year)
                .filter(player -> !drafted.contains(player.getId())).map(GamePlayer::view).toList();
        var debut = pool.stream().filter(player -> player.getEntryType().equals("DEBUT") && player.getEntryYear() == year + 1)
                .map(GamePlayer::view).toList();
        return new Entrants(undrafted, debut);
    }

    @Transactional
    public Dashboard prepare(String key, UUID id, boolean includeUser) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = marketStage(save);
        long since = latestActivity(save);
        prepareRosters(save, offseason, team -> includeUser || !team.equals(save.getTeamCode()));
        return dashboard(save, changesSince(save, since));
    }

    @Transactional
    public Dashboard prepareUser(String key, UUID id) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = marketStage(save);
        long since = latestActivity(save);
        prepareRosters(save, offseason, save.getTeamCode()::equals);
        return dashboard(save, changesSince(save, since));
    }

    @Transactional
    public Dashboard startNextSeason(String key, UUID id) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = marketStage(save);
        long since = latestActivity(save);
        prepareRosters(save, offseason, team -> !team.equals(save.getTeamCode()));
        if (!readiness(market.finance(save)).stream().allMatch(ClubReadiness::ready)) {
            return dashboard(save, changesSince(save, since));
        }
        int year = save.rosterSeasonEndYear();
        LocalDate planned = SeasonRules.forYear(year).openingDay();
        LocalDate opening = planned.isAfter(save.getGameDate()) ? planned : save.getGameDate().plusDays(1);
        if (opening.isAfter(SeasonRules.forYear(year).regularEnd().minusDays(42))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "정규시즌 일정 43일을 편성할 수 있는 날짜가 부족합니다.");
        }
        seasons.advancePreparationClock(save, opening);
        if (!readiness(market.finance(save)).stream().allMatch(ClubReadiness::ready)) {
            return dashboard(save, changesSince(save, since));
        }
        save.startSeason(year, opening);
        initializer.ensureInitialized(save);
        offseason.openNextSeason(opening);
        return dashboard(save, changesSince(save, since));
    }

    private void prepareRosters(SaveGame save, Offseason offseason, Predicate<String> selected) {
        var finance = market.finance(save);
        var targets = new HashMap<String, Integer>();
        finance.budgets().keySet().stream().filter(selected).forEach(team -> targets.put(team,
                team.equals(save.getTeamCode()) ? ClubBudget.MIN_ROSTER : CPU_TARGET_ROSTER));
        LocalDate deadline = SeasonRules.forYear(save.rosterSeasonEndYear()).regularEnd().minusDays(43);
        boolean needsPlayers = targets.entrySet().stream()
                .anyMatch(target -> finance.budgets().get(target.getKey()).rosterSize() < target.getValue());
        if (needsPlayers) {
            LocalDate close = freeAgency.latestOpenDate(save);
            if (!close.isAfter(deadline)) seasons.advancePreparationClock(save, close);
        }
        clearSpaceForShortClubs(save, selected, cheapestAvailableSalary(save));
        rookieContracts.automate(save, offseason, selected);
        LocalDate close = save.getGameDate().plusDays(FreeAgencyRules.OFFER_PERIOD_DAYS);
        if (!close.isAfter(deadline)) {
            if (freeAgency.prepareOffers(save, targets) > 0) seasons.advancePreparationClock(save, close);
            finishShortRosters(save, deadline, targets, selected);
        }
        repairRotations(save);
    }

    private void finishShortRosters(SaveGame save, LocalDate deadline, Map<String, Integer> targets,
                                    Predicate<String> selected) {
        var budgets = market.finance(save).budgets();
        var shortClubs = new HashMap<String, Integer>();
        targets.keySet().stream().filter(team -> budgets.get(team).rosterSize() < ClubBudget.MIN_ROSTER)
                .forEach(team -> shortClubs.put(team, ClubBudget.MIN_ROSTER));
        if (shortClubs.isEmpty()) return;
        LocalDate close = save.getGameDate().plusDays(FreeAgencyRules.OFFER_PERIOD_DAYS);
        if (!close.isAfter(deadline)) {
            clearSpaceForShortClubs(save, shortClubs::containsKey, cheapestAvailableSalary(save));
            if (freeAgency.prepareOffers(save, shortClubs) > 0) seasons.advancePreparationClock(save, close);
        }
        // The affordable real-player pool has been exhausted for teams still below ten.
        if (!save.getGameDate().isAfter(deadline)) {
            clearSpaceForShortClubs(save, shortClubs::containsKey, FreeAgencyRules.MIN_ANNUAL_SALARY);
            fillLastResort(save, selected);
        }
    }

    private long cheapestAvailableSalary(SaveGame save) {
        return market.rosters(save).all().values().stream().filter(GamePlayer::isFreeAgent)
                .filter(player -> !player.getEntryType().equals("REPLACEMENT"))
                .mapToLong(FreeAgencyRules::minimumAnnualSalary).min().orElse(FreeAgencyRules.MIN_ANNUAL_SALARY);
    }

    private void clearSpaceForShortClubs(SaveGame save, Predicate<String> selected, long cheapest) {
        var finance = market.finance(save);
        for (String team : finance.budgets().keySet().stream().filter(selected).sorted().toList()) {
            ClubBudget budget = finance.budgets().get(team);
            var future = new HashMap<Integer, Long>();
            finance.future().get(team).forEach(value -> future.put(value.seasonEndYear(), value.capRoom()));
            var remaining = new ArrayList<>(finance.rosters().forTeam(team));
            var releases = new ArrayList<GamePlayer>();
            while (requiresSpace(budget, future, cheapest)) {
                long roomNeeded = Math.max(0, cheapest * Math.max(0, ClubBudget.MIN_ROSTER
                        - budget.rosterSize() - budget.reservedSlots()) - budget.capRoom());
                long replacementCost = budget.rosterSize() + budget.reservedSlots() <= ClubBudget.MIN_ROSTER ? cheapest : 0;
                GamePlayer expendable = remaining.stream().filter(player ->
                                roomNeeded > 0 && player.getSalary() > replacementCost
                                || future.entrySet().stream().anyMatch(year -> year.getValue() < 0
                                && player.salaryInSeason(year.getKey()) > 0))
                        .min(Comparator.comparingDouble((GamePlayer player) -> player.getRatings().overall()
                                / (double) Math.max(1, player.getSalary())).thenComparing(GamePlayer::getId)).orElse(null);
                if (expendable == null) break;
                releases.add(expendable);
                remaining.remove(expendable);
                budget = budget.project(-expendable.getSalary(), -1);
                future.replaceAll((year, room) -> room + expendable.salaryInSeason(year));
            }
            if (requiresSpace(budget, future, cheapest)) continue;
            for (GamePlayer player : releases) {
                activity.save(new ContractActivity(save, ContractActivity.Kind.RELEASE, player, team, player.getSalary(),
                        player.getContractEndYear()));
                player.release();
            }
        }
    }

    private static boolean requiresSpace(ClubBudget budget, Map<Integer, Long> future, long salary) {
        int needed = Math.max(0, ClubBudget.MIN_ROSTER - budget.rosterSize() - budget.reservedSlots());
        return budget.capRoom() < salary * needed || future.values().stream().anyMatch(room -> room < 0);
    }

    private void fillLastResort(SaveGame save, Predicate<String> selected) {
        var finance = market.finance(save);
        int year = save.rosterSeasonEndYear();
        long salary = FreeAgencyRules.MIN_ANNUAL_SALARY;
        for (String team : finance.budgets().keySet().stream().filter(selected).sorted().toList()) {
            var budget = finance.budgets().get(team);
            int needed = ClubBudget.MIN_ROSTER - budget.rosterSize() - budget.reservedSlots();
            if (needed <= 0 || !budget.project(salary * needed, needed).violations().isEmpty()
                    || finance.future().get(team).stream().anyMatch(projection -> projection.capRoom() < 0)) continue;
            var roster = new ArrayList<>(finance.rosters().forTeam(team));
            String prefix = "replacement-" + save.getId() + "-" + year + "-" + team + "-";
            long count = finance.rosters().all().values().stream().filter(p -> p.getSourceId().startsWith(prefix)).count();
            for (int i = 1; i <= needed; i++) {
                String position = LineupService.missingPositions(roster).stream().findFirst().orElse(POSITIONS.get((i - 1) % 5));
                long number = count + i;
                var ratings = new Ratings(44, 45, 43, 42, 37, 49, 41, 41, 45, 45, 48, 42, 43);
                var source = catalog.save(new Player(new Catalog.Player(prefix + number,
                        "가상 대체 선수 " + team + " " + year + "-" + number,
                        26, position, position.equals("C") ? 82 : 76, position.equals("C") ? 239 : 200,
                        ratings, 0, 0, null, "REPLACEMENT", year)));
                var player = new GamePlayer(save, source, 0);
                player.signWith(team, salary, year);
                players.save(player);
                roster.add(player);
                activity.save(new ContractActivity(save, ContractActivity.Kind.SIGNING, player, team, salary, year));
            }
        }
    }

    private void repairRotations(SaveGame save) {
        market.rosters(save).byTeam().forEach((team, roster) -> lineups.rosterChanged(save, team, roster));
    }

    private List<ClubReadiness> readiness(MarketStateService.FinanceState finance) {
        return finance.budgets().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(team -> {
            String code = team.getKey();
            var roster = finance.rosters().forTeam(code);
            var budget = team.getValue();
            List<String> issues = new ArrayList<>();
            for (ClubBudget.Violation violation : budget.violations()) {
                issues.add(violation == ClubBudget.Violation.ROSTER_MINIMUM
                        ? "선수 " + (ClubBudget.MIN_ROSTER - roster.size()) + "명이 더 필요합니다. FA 영입 또는 신인 계약을 진행하세요."
                        : violation.message());
            }
            if (roster.size() >= ClubBudget.MIN_ROSTER && (roster.stream().filter(GamePlayer::isStarter).count() != 5
                    || roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum() != 240)) {
                issues.add("선발 5명과 출전 시간 240분을 설정하세요.");
            }
            if (finance.future().get(code).stream().anyMatch(year -> year.capRoom() < 0)) {
                issues.add("향후 확정 또는 예약 연봉이 하드캡을 초과합니다.");
            }
            return new ClubReadiness(code, budget, issues.isEmpty(), issues, Math.max(0, ClubBudget.MIN_ROSTER - roster.size()),
                    LineupService.missingPositions(roster));
        }).toList();
    }

    private Offseason marketStage(SaveGame save) {
        if (save.getSeasonPhase() != SeasonPhase.OFFSEASON) throw new ResponseStatusException(HttpStatus.CONFLICT, "오프시즌이 아닙니다.");
        var offseason = offseasons.findBySaveIdAndCompletedYear(save.getId(), save.getSeasonEndYear()).orElseThrow();
        if (offseason.getDraftEndedOn() == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "드래프트를 먼저 완료하세요.");
        return offseason;
    }

    private Dashboard dashboard(SaveGame save) {
        return dashboard(save, List.of());
    }

    private long latestActivity(SaveGame save) {
        return activity.findFirstBySaveIdOrderByIdDesc(save.getId()).map(log -> log.view().id()).orElse(0L);
    }

    private List<ContractActivity.View> changesSince(SaveGame save, long id) {
        return activity.findBySaveIdAndIdGreaterThanOrderById(save.getId(), id).stream().map(ContractActivity::view).toList();
    }

    private Dashboard dashboard(SaveGame save, List<ContractActivity.View> changes) {
        var history = offseasons.findBySaveIdOrderByCompletedYearDesc(save.getId()).stream().map(OffseasonService::summary).toList();
        int year = save.getSeasonEndYear();
        boolean active = save.getSeasonPhase() == SeasonPhase.OFFSEASON;
        var details = active ? history.stream().filter(record -> record.completedYear() == year).findFirst().orElseThrow() : null;
        Stage stage = Stage.IN_SEASON;
        if (active) stage = details.lotteryOn() == null ? Stage.PRE_DRAFT : details.draftEndedOn() == null ? Stage.DRAFT : Stage.MARKET;
        else if (save.getSeasonPhase() == SeasonPhase.COMPLETE) stage = SeasonRules.forYear(year).draftDay() == null
                ? Stage.FINAL_SEASON : Stage.READY_TO_BEGIN;
        List<ClubReadiness> clubs = active ? readiness(market.finance(save)) : List.of();
        LocalDate planned = year < 2022 ? SeasonRules.forYear(year + 1).openingDay() : null;
        return new Dashboard(year, save.getGameDate(), stage, details, planned,
                stage == Stage.MARKET && clubs.stream().allMatch(ClubReadiness::ready), clubs, history, changes);
    }

    private static SeasonSummary summary(Offseason record) {
        return new SeasonSummary(record.getCompletedYear(), record.getChampionTeam(), record.getFinalsEndedOn(),
                record.getStartedOn(), record.getDraftDay(), record.getLotteryOn(), record.getDraftEndedOn(),
                record.getNextSeasonOpenedOn());
    }

    public enum Stage { IN_SEASON, READY_TO_BEGIN, PRE_DRAFT, DRAFT, MARKET, FINAL_SEASON }
    public record Dashboard(int seasonEndYear, LocalDate gameDate, Stage stage, SeasonSummary active,
                            LocalDate plannedOpening, boolean canStart, List<ClubReadiness> clubs,
                            List<SeasonSummary> history, List<ContractActivity.View> changes) {}
    public record SeasonSummary(int completedYear, String championTeam, LocalDate finalsEndedOn, LocalDate startedOn,
                                LocalDate draftDay, LocalDate lotteryOn, LocalDate draftEndedOn, LocalDate nextSeasonOpenedOn) {}
    public record ClubReadiness(String teamCode, ClubBudget budget, boolean ready, List<String> issues,
                                int playersNeeded, List<String> missingPositions) {}
    public record Entrants(List<GamePlayer.View> undrafted, List<GamePlayer.View> debut) {}
}
