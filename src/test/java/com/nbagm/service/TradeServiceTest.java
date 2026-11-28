package com.nbagm.service;

import com.nbagm.entity.GamePick;
import com.nbagm.entity.GamePlayer;
import com.nbagm.entity.SaveGame;
import com.nbagm.market.ClubBudget;
import com.nbagm.market.TradeValues.Direction;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TradeServiceTest {
    @Test
    void rejectsOwnedButRetiredPlayerAndUsedPick() {
        var save = new SaveGame("owner", "ATL");
        var market = mock(MarketStateService.class);
        var inactivePlayer = mock(GamePlayer.class);
        var usedPick = mock(GamePick.class);
        when(inactivePlayer.getTeamCode()).thenReturn("ATL");
        when(inactivePlayer.isRetired()).thenReturn(true);
        when(usedPick.getOwnerTeam()).thenReturn("ATL");
        when(usedPick.isUsed()).thenReturn(true);
        var budget = new ClubBudget(101_869_000, 90_000_000, 0, 12, 0);
        var club = new MarketStateService.Club(List.of(), List.of(), budget, Direction.BALANCED, List.of());
        var state = new MarketStateService.State(save, Map.of(1L, inactivePlayer), Map.of(10L, usedPick),
                Map.of("ATL", club, "BOS", club), Map.of());
        when(market.owned("key", save.getId())).thenReturn(save);
        when(market.load(save)).thenReturn(state);
        var trades = new TradeService(market, null, null);
        var result = trades.preview("key", save.getId(), new TradeService.TradeRequest("BOS",
                new TradeService.Selection(List.of(1L), List.of(10L)),
                new TradeService.Selection(List.of(), List.of(200L))));
        assertThat(result.acceptable()).isFalse();
        assertThat(result.issues()).extracting(TradeService.Issue::code)
                .contains("PLAYER_RETIRED", "PICK_UNAVAILABLE", "PICK_OWNERSHIP");
    }
}
