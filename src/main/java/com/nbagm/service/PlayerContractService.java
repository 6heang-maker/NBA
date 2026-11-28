package com.nbagm.service;

import com.nbagm.entity.ContractActivity;
import com.nbagm.entity.GamePlayer;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.ContractTerms;
import com.nbagm.market.FreeAgencyRules;
import com.nbagm.repository.ContractActivityRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;

@Service
public class PlayerContractService {
    private final MarketStateService market;
    private final ContractActivityRepository activity;
    private final LineupService lineups;

    public PlayerContractService(MarketStateService market, ContractActivityRepository activity, LineupService lineups) {
        this.market = market;
        this.activity = activity;
        this.lineups = lineups;
    }

    @Transactional
    public ContractActivity.View release(String key, UUID saveId, Long playerId) {
        var save = market.locked(key, saveId);
        var finance = market.finance(save);
        String team = save.getTeamCode();
        GamePlayer player = ownedPlayer(finance, team, playerId);
        MarketStateService.requireLegal(save, finance.budgets().get(team).project(-player.getSalary(), -1));

        var released = activity.save(new ContractActivity(save, ContractActivity.Kind.RELEASE, player, team,
                player.getSalary(), player.getContractEndYear()));
        player.release();
        var remaining = finance.rosters().forTeam(team).stream().filter(member -> member != player).toList();
        lineups.ensureConfigured(save, team, remaining);
        return released.view();
    }

    @Transactional
    public ContractActivity.View renew(String key, UUID saveId, Long playerId, ContractTerms terms) {
        var save = market.locked(key, saveId);
        MarketStateService.requireTerms(terms);
        var finance = market.finance(save);
        String team = save.getTeamCode();
        GamePlayer player = ownedPlayer(finance, team, playerId);
        int year = save.rosterSeasonEndYear();
        if (player.getContractEndYear() != year || player.getExtension() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "이번 시즌에 만료되는 계약만 조기 연장할 수 있습니다.");
        }
        if (terms.annualSalary() < Math.max(player.getSalary(), FreeAgencyRules.minimumAnnualSalary(player))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 연봉과 선수의 최소 희망 연봉을 모두 충족해야 합니다.");
        }
        if (terms.annualSalary() > finance.futureTermRoom(team, year + 1, terms.years(), null)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "연장 적용 시즌의 샐러리캡을 초과합니다.");
        }
        int endYear = player.getContractEndYear() + terms.years();
        player.reserveExtension(terms.annualSalary(), year + 1, endYear);
        return activity.save(new ContractActivity(save, ContractActivity.Kind.RENEWAL, player, team,
                terms.annualSalary(), endYear)).view();
    }

    @Transactional(readOnly = true)
    public List<ContractActivity.View> history(String key, UUID saveId) {
        market.owned(key, saveId);
        return activity.findBySaveIdOrderByGameDateDescIdDesc(saveId).stream().map(ContractActivity::view).toList();
    }

    private static GamePlayer ownedPlayer(MarketStateService.FinanceState finance, String team, Long id) {
        GamePlayer player = finance.rosters().all().get(id);
        if (player == null || !team.equals(player.getTeamCode()) || player.isRetired()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "내 구단의 계약 선수를 찾을 수 없습니다.");
        }
        return player;
    }
}
