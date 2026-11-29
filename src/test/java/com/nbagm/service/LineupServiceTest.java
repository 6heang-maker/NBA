package com.nbagm.service;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.*;
import com.nbagm.repository.TacticRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LineupServiceTest {
    @Test
    void signingLeavesEveryPreviouslyAssignedUserMinuteAndStarterUntouched() {
        var save = new SaveGame("owner", "ATL");
        var tactics = mock(TacticRepository.class);
        var lineups = new LineupService(null, tactics);
        var positions = List.of("PG", "SG", "SF", "PF", "C");
        var minutes = List.of(40, 38, 36, 35, 33, 19, 16, 12, 7, 4);
        var roster = new ArrayList<GamePlayer>();
        for (int i = 0; i < minutes.size(); i++) {
            var player = player(save, "ATL", i, positions.get(i % 5), 58);
            player.setRotation(i < 5, minutes.get(i));
            roster.add(player);
        }
        when(tactics.findBySaveIdAndTeamCode(save.getId(), "ATL")).thenReturn(Optional.of(
                new Tactic(save, "ATL", OffenseStyle.FEATURED, DefenseStyle.PRESS, PaceStyle.FAST, 0L)));
        var arrival = player(save, "ATL", 10, "G", 92);
        roster.add(arrival);

        lineups.rosterChanged(save, "ATL", roster);

        assertThat(roster.stream().filter(GamePlayer::isStarter).map(GamePlayer::getId))
                .containsExactly(0L, 1L, 2L, 3L, 4L);
        assertThat(roster.subList(0, minutes.size())).extracting(GamePlayer::getRotationMinutes)
                .containsExactlyElementsOf(minutes);
        assertThat(arrival.getRotationMinutes()).isZero();
    }

    @Test
    void tradeArrivalCanEarnCpuMinutesEvenWhenPreviousRotationWasValid() {
        var save = new SaveGame("owner", "ATL");
        var tactics = mock(TacticRepository.class);
        var lineups = new LineupService(null, tactics);

        for (String team : List.of("ATL", "BOS")) {
            when(tactics.findBySaveIdAndTeamCode(save.getId(), team)).thenReturn(Optional.of(
                    new Tactic(save, team, OffenseStyle.BALANCED, DefenseStyle.NORMAL, PaceStyle.NORMAL, null)));
            var roster = new ArrayList<GamePlayer>();
            var positions = List.of("PG", "SG", "SF", "PF", "C");
            for (int i = 0; i < 10; i++) {
                var player = player(save, team, i, positions.get(i % 5), 58);
                player.setRotation(i < 5, i < 5 ? 34 : 14);
                roster.add(player);
            }
            var arrival = player(save, team, 10, "F", 72);
            roster.add(arrival);

            lineups.rosterChanged(save, team, roster);

            assertThat(roster.stream().filter(GamePlayer::isStarter)).hasSize(5);
            assertThat(roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum()).isEqualTo(240);
            assertThat(arrival.isStarter()).isEqualTo(team.equals("BOS"));
            assertThat(arrival.getRotationMinutes()).isEqualTo(team.equals("BOS") ? 34 : 0);
        }
    }

    private GamePlayer player(SaveGame save, String team, long id, String position, int value) {
        var ratings = new Ratings(value, value, value, value, value, value, value, value, value, value, value, value, value);
        var data = new Catalog.Player("test-" + id, "Player " + id, 25, position, 78, 220,
                ratings, 1_000_000, 2020, team, "ROSTER", 2019, null);
        var player = new GamePlayer(save, new Player(data), data.salary());
        ReflectionTestUtils.setField(player, "id", id);
        return player;
    }
}
