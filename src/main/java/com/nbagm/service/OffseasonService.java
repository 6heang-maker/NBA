package com.nbagm.service;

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
import java.util.stream.Collectors;

@Service
public class OffseasonService {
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

    public OffseasonService(MarketStateService market, OffseasonRepository offseasons, PlayoffSeriesRepository finals,
                            RookieRightRepository rights, SeasonService seasons, SeasonInitializer initializer,
                            PlayerDevelopmentService development, LineupService lineups, FreeAgencyService freeAgency,
                            RookieContractService rookieContracts, ContractActivityRepository activity) {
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
        LocalDate lastPreparationDay = SeasonRules.forYear(save.rosterSeasonEndYear()).openingDay().plusDays(29);
        for (int i = 0; i < 6; i++) {
            clearSpaceForShortClubs(save);
            if (save.getGameDate().plusDays(3).isAfter(lastPreparationDay)) break;
            freeAgency.automatedOffers(save, false);
            if (includeUser) freeAgency.automatedOffers(save, true);
            seasons.advanceClock(save, save.getGameDate().plusDays(3));
            rookieContracts.automate(save, offseason, includeUser);
            var finance = market.finance(save);
            boolean notReady = finance.budgets().entrySet().stream()
                    .filter(team -> includeUser || !team.getKey().equals(save.getTeamCode()))
                    .anyMatch(team -> team.getValue().rosterSize() < ClubBudget.MIN_ROSTER);
            if (!notReady) break;
        }
        repairRotations(save);
        return dashboard(save);
    }

    @Transactional
    public Dashboard startNextSeason(String key, UUID id) {
        SaveGame save = market.locked(key, id);
        Offseason offseason = marketStage(save);
        repairRotations(save);
        if (!readiness(market.finance(save)).stream().allMatch(ClubReadiness::ready)) return dashboard(save);
        int year = save.rosterSeasonEndYear();
        LocalDate planned = SeasonRules.forYear(year).openingDay();
        LocalDate opening = planned.isAfter(save.getGameDate()) ? planned : save.getGameDate().plusDays(1);
        if (opening.isAfter(SeasonRules.forYear(year).regularEnd().minusDays(42))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "정규시즌 일정 43일을 편성할 수 있는 날짜가 부족합니다.");
        }
        seasons.advanceClock(save, opening);
        if (!readiness(market.finance(save)).stream().allMatch(ClubReadiness::ready)) return dashboard(save);
        save.startSeason(year, opening);
        initializer.ensureInitialized(save);
        offseason.openNextSeason(opening);
        return dashboard(save);
    }

    private void clearSpaceForShortClubs(SaveGame save) {
        var finance = market.finance(save);
        long cheapest = finance.rosters().all().values().stream().filter(GamePlayer::isFreeAgent)
                .mapToLong(FreeAgencyRules::minimumAnnualSalary).min().orElse(Long.MAX_VALUE);
        if (cheapest == Long.MAX_VALUE) return;
        for (var team : finance.budgets().entrySet()) {
            String code = team.getKey();
            ClubBudget budget = team.getValue();
            int needed = ClubBudget.MIN_ROSTER - budget.rosterSize() - budget.reservedSlots();
            if (code.equals(save.getTeamCode()) || needed <= 0 || budget.capRoom() >= cheapest) continue;
            var expendable = finance.rosters().forTeam(code).stream()
                    .filter(player -> budget.capRoom() + player.getSalary() >= cheapest * (needed + 1))
                    .min(Comparator.comparingDouble(player -> player.getRatings().overall() / (double) player.getSalary()));
            expendable.ifPresent(player -> {
                activity.save(new ContractActivity(save, ContractActivity.Kind.RELEASE, player, code, player.getSalary(),
                        player.getContractEndYear()));
                player.release();
            });
        }
    }

    private void repairRotations(SaveGame save) {
        market.rosters(save).byTeam().forEach((team, roster) -> lineups.ensureConfigured(save, team, roster));
    }

    private List<ClubReadiness> readiness(MarketStateService.FinanceState finance) {
        return finance.budgets().entrySet().stream().sorted(Map.Entry.comparingByKey()).map(team -> {
            String code = team.getKey();
            var roster = finance.rosters().forTeam(code);
            var budget = team.getValue();
            List<String> issues = new ArrayList<>();
            for (ClubBudget.Violation violation : budget.violations()) {
                issues.add(violation == ClubBudget.Violation.ROSTER_MINIMUM
                        ? "선수 " + (ClubBudget.MIN_ROSTER - roster.size()) + "명이 더 필요합니다."
                        : violation.message());
            }
            if (roster.size() >= ClubBudget.MIN_ROSTER && (roster.stream().filter(GamePlayer::isStarter).count() != 5
                    || roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum() != 240)) {
                issues.add("선발 5명과 출전 시간 240분을 설정하세요.");
            }
            if (finance.future().get(code).stream().anyMatch(year -> year.capRoom() < 0)) {
                issues.add("향후 확정 또는 예약 연봉이 하드캡을 초과합니다.");
            }
            return new ClubReadiness(code, budget, issues.isEmpty(), issues);
        }).toList();
    }

    private Offseason marketStage(SaveGame save) {
        if (save.getSeasonPhase() != SeasonPhase.OFFSEASON) throw new ResponseStatusException(HttpStatus.CONFLICT, "오프시즌이 아닙니다.");
        var offseason = offseasons.findBySaveIdAndCompletedYear(save.getId(), save.getSeasonEndYear()).orElseThrow();
        if (offseason.getDraftEndedOn() == null) throw new ResponseStatusException(HttpStatus.CONFLICT, "드래프트를 먼저 완료하세요.");
        return offseason;
    }

    private Dashboard dashboard(SaveGame save) {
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
                stage == Stage.MARKET && clubs.stream().allMatch(ClubReadiness::ready), clubs, history);
    }

    private static SeasonSummary summary(Offseason record) {
        return new SeasonSummary(record.getCompletedYear(), record.getChampionTeam(), record.getFinalsEndedOn(),
                record.getStartedOn(), record.getDraftDay(), record.getLotteryOn(), record.getDraftEndedOn(),
                record.getNextSeasonOpenedOn());
    }

    public enum Stage { IN_SEASON, READY_TO_BEGIN, PRE_DRAFT, DRAFT, MARKET, FINAL_SEASON }
    public record Dashboard(int seasonEndYear, LocalDate gameDate, Stage stage, SeasonSummary active,
                            LocalDate plannedOpening, boolean canStart, List<ClubReadiness> clubs,
                            List<SeasonSummary> history) {}
    public record SeasonSummary(int completedYear, String championTeam, LocalDate finalsEndedOn, LocalDate startedOn,
                                LocalDate draftDay, LocalDate lotteryOn, LocalDate draftEndedOn, LocalDate nextSeasonOpenedOn) {}
    public record ClubReadiness(String teamCode, ClubBudget budget, boolean ready, List<String> issues) {}
    public record Entrants(List<GamePlayer.View> undrafted, List<GamePlayer.View> debut) {}
}
