package com.nbagm.service;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.GamePlayer;
import com.nbagm.entity.Player;
import com.nbagm.entity.Ratings;
import com.nbagm.entity.SaveGame;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.FreeAgencyRules;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OpeningRosterOffersTest {
    @Test
    void clubsWithOnlyMinimumSalaryRoomReachTenBeforeAnyoneAddsDepth() {
        var save = new SaveGame("owner", "ATL");
        long minimum = FreeAgencyRules.MIN_ANNUAL_SALARY;
        long cap = 109_140_000;
        var budgets = Map.of("ATL", new ClubBudget(cap, 72_000_000, 0, 9, 0),
                "BOS", new ClubBudget(cap, cap - minimum * 2, 0, 8, 0),
                "LAL", new ClubBudget(cap, 79_000_000, 0, 9, 0));
        var pool = new LinkedHashMap<Long, GamePlayer>();
        for (long id = 1; id <= 5; id++) pool.put(id, freeAgent(save, id, 55, "FA"));
        pool.put(6L, freeAgent(save, 6, 66, "FA"));
        pool.put(7L, freeAgent(save, 7, 43, "REPLACEMENT"));
        var state = new MarketStateService.FinanceState(new MarketStateService.Rosters(pool, Map.of()), budgets, Map.of());

        var offers = FreeAgencyService.planOpeningOffers(state, Map.of("BOS", 13, "LAL", 13), Set.of(6L), 1);

        assertThat(offers).extracting(FreeAgencyService.OpeningOffer::team).containsExactly("BOS", "BOS", "LAL", "LAL");
        assertThat(offers).extracting(offer -> offer.player().getId()).containsExactly(1L, 2L, 3L, 4L);
        assertThat(offers).allMatch(offer -> offer.salary() == minimum);
    }

    private static GamePlayer freeAgent(SaveGame save, long id, int value, String entryType) {
        var ratings = new Ratings(value, value, value, value, value, value, value, value, value, value, value, value, value);
        var source = new Player(new Catalog.Player("test-" + id, "FA " + id, 26, "PG", 74, 185, ratings,
                0, 0, null, entryType, 2020));
        var player = new GamePlayer(save, source, 0);
        ReflectionTestUtils.setField(player, "id", id);
        return player;
    }
}
