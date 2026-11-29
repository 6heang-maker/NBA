package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.FreeAgencyRules;
import com.nbagm.repository.ContractActivityRepository;
import com.nbagm.repository.RookieRightRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.ArrayList;
import java.util.UUID;

@Service
public class RookieContractService {
    private final RookieRightRepository rights;
    private final ContractActivityRepository activity;
    private final MarketStateService market;
    private final FreeAgencyService freeAgency;
    private final LineupService lineups;

    public RookieContractService(RookieRightRepository rights, ContractActivityRepository activity,
                                 MarketStateService market, FreeAgencyService freeAgency, LineupService lineups) {
        this.rights = rights;
        this.activity = activity;
        this.market = market;
        this.freeAgency = freeAgency;
        this.lineups = lineups;
    }

    @Transactional
    public DraftService.RightView resolve(String key, UUID id, Long rightId, boolean sign) {
        SaveGame save = market.locked(key, id);
        RookieRight right = rights.findByIdAndOffseasonSaveId(rightId, id)
                .filter(row -> row.getTeamCode().equals(save.getTeamCode()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "내 구단의 계약권을 찾을 수 없습니다."));
        if (right.getStatus() != RookieRight.Status.UNSIGNED || right.getPlayer().isRetired()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이미 처리된 계약권입니다.");
        }
        if (!freeAgency.marketOpen(save)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "드래프트를 마친 뒤 계약권을 처리할 수 있습니다.");
        }
        if (sign) {
            var finance = market.finance(save);
            String problem = problem(save, right, finance);
            if (problem != null) throw new ResponseStatusException(HttpStatus.CONFLICT, problem);
            sign(save, right, finance);
        } else {
            right.getPlayer().setDraftRights(null);
            right.resolve(RookieRight.Status.RENOUNCED, save.getGameDate());
        }
        return DraftService.rightView(right);
    }

    void automate(SaveGame save, Offseason offseason, java.util.function.Predicate<String> selected) {
        for (RookieRight right : rights.findByOffseasonIdOrderByPickNumber(offseason.getId())) {
            if (right.getStatus() != RookieRight.Status.UNSIGNED || right.getPlayer().isRetired()
                    || !selected.test(right.getTeamCode())) continue;
            var finance = market.finance(save);
            if (problem(save, right, finance) != null) continue;
            var projected = finance.budgets().get(right.getTeamCode()).project(right.getAnnualSalary(), 1);
            // Leave enough money for affordable minimum-roster signings before buying extra upside.
            int needed = Math.max(0, ClubBudget.MIN_ROSTER - projected.rosterSize() - projected.reservedSlots());
            if (projected.capRoom() < FreeAgencyRules.MIN_ANNUAL_SALARY * needed) continue;
            sign(save, right, finance);
        }
    }

    private static String problem(SaveGame save, RookieRight right, MarketStateService.FinanceState finance) {
        ClubBudget projected = finance.budgets().get(right.getTeamCode()).project(right.getAnnualSalary(), 1);
        var violations = projected.violations(MarketStateService.requireMinimum(save));
        if (!violations.isEmpty()) return violations.getFirst().message();
        if (right.getAnnualSalary() > finance.futureTermRoom(right.getTeamCode(), save.rosterSeasonEndYear(),
                right.getContractYears(), null)) return "신인 계약 기간의 샐러리캡을 초과합니다.";
        return null;
    }

    private void sign(SaveGame save, RookieRight right, MarketStateService.FinanceState finance) {
        GamePlayer player = right.getPlayer();
        int endYear = save.rosterSeasonEndYear() + right.getContractYears() - 1;
        player.signWith(right.getTeamCode(), right.getAnnualSalary(), endYear);
        right.resolve(RookieRight.Status.SIGNED, save.getGameDate());
        var roster = new ArrayList<>(finance.rosters().forTeam(right.getTeamCode()));
        roster.add(player);
        lineups.ensureConfigured(save, right.getTeamCode(), roster);
        activity.save(new ContractActivity(save, ContractActivity.Kind.SIGNING, player, right.getTeamCode(),
                right.getAnnualSalary(), endYear));
    }
}
