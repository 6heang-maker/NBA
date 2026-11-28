package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class StandingsServiceTest {
    @Test
    void headToHeadBreaksEqualOverallRecordBeforeOtherMetrics() {
        UUID saveId = UUID.randomUUID();
        SeasonTeamRepository teams = mock(SeasonTeamRepository.class);
        GameMatchRepository matches = mock(GameMatchRepository.class);
        when(teams.findBySaveIdOrderByConferenceAscTeamCodeAsc(saveId)).thenReturn(List.of(
                seasonTeam("AAA", 4), seasonTeam("BBB", 3), seasonTeam("CCC", 2), seasonTeam("DDD", 1)));
        List<GameMatch> results = List.of(game("AAA", "BBB", 100, 90),
                game("CCC", "AAA", 100, 90), game("BBB", "DDD", 80, 70));
        when(matches.findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAsc(saveId, 2019, MatchType.REGULAR_SEASON))
                .thenReturn(results);

        List<StandingsService.StandingView> east = new StandingsService(teams, matches).standings(saveId, 2019).get("EAST");
        assertThat(east.stream().map(StandingsService.StandingView::teamCode).toList())
                .containsSubsequence("AAA", "BBB");
    }

    @Test
    void storedLotteryOrderMakesEmptyStandingsStable() {
        UUID saveId = UUID.randomUUID();
        SeasonTeamRepository teams = mock(SeasonTeamRepository.class);
        GameMatchRepository matches = mock(GameMatchRepository.class);
        when(teams.findBySaveIdOrderByConferenceAscTeamCodeAsc(saveId)).thenReturn(List.of(
                seasonTeam("AAA", 2), seasonTeam("BBB", 1), seasonTeam("CCC", 3)));
        when(matches.findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAsc(saveId, 2019, MatchType.REGULAR_SEASON))
                .thenReturn(List.of());
        StandingsService service = new StandingsService(teams, matches);

        List<String> first = service.standings(saveId, 2019).get("EAST").stream()
                .map(StandingsService.StandingView::teamCode).toList();
        List<String> second = service.standings(saveId, 2019).get("EAST").stream()
                .map(StandingsService.StandingView::teamCode).toList();
        assertThat(first).containsExactly("BBB", "AAA", "CCC").isEqualTo(second);
    }

    private static SeasonTeam seasonTeam(String code, int lottery) {
        return new SeasonTeam(new SaveGame("owner", "AAA"), new Team(code, code, "EAST"), lottery);
    }

    private static GameMatch game(String home, String away, int homeScore, int awayScore) {
        GameMatch match = mock(GameMatch.class);
        when(match.getHomeTeamCode()).thenReturn(home);
        when(match.getAwayTeamCode()).thenReturn(away);
        when(match.getHomeScore()).thenReturn(homeScore);
        when(match.getAwayScore()).thenReturn(awayScore);
        return match;
    }
}
