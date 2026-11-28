package com.nbagm.season;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class RegularSeasonSchedulerTest {
    private static final List<String> EAST = List.of("ATL","BOS","BKN","CHA","CHI","CLE","DET","IND","MIA","MIL","NYK","ORL","PHI","TOR","WAS");
    private static final List<String> WEST = List.of("DAL","DEN","GSW","HOU","LAC","LAL","MEM","MIN","NOP","OKC","PHX","POR","SAC","SAS","UTA");

    @Test
    void creates645GamesWithExactTeamAndHomeAwayCounts() {
        var scheduler = new RegularSeasonScheduler();
        var games = scheduler.generate(teams(), 2019);
        assertThat(games).hasSize(645);
        assertThat(games.stream().map(game -> game.date() + ":" + game.homeTeam()).distinct()).hasSize(645);
        assertThat(games.stream().map(game -> game.date() + ":" + game.awayTeam()).distinct()).hasSize(645);
        assertThat(games.stream().flatMap(game -> java.util.stream.Stream.of(
                game.date() + ":" + game.homeTeam(), game.date() + ":" + game.awayTeam())).distinct())
                .hasSize(1290);
        assertThat(games.stream().map(game -> unordered(game.homeTeam(), game.awayTeam()) + ":" +
                (sameConference(game.homeTeam(), game.awayTeam()) ? game.homeTeam() : "cross")).distinct()).hasSize(645);

        for (String team : all()) {
            var teamGames = games.stream().filter(game -> game.homeTeam().equals(team) || game.awayTeam().equals(team)).toList();
            long home = teamGames.stream().filter(game -> game.homeTeam().equals(team)).count();
            long conference = teamGames.stream().filter(game -> sameConference(game.homeTeam(), game.awayTeam())).count();
            assertThat(teamGames).hasSize(43);
            assertThat(home).isIn(21L, 22L);
            assertThat(conference).isEqualTo(28);
        }
        assertThat(games.stream().filter(game -> EAST.contains(game.homeTeam()) && WEST.contains(game.awayTeam())).count())
                .isIn(112L, 113L);
    }

    @Test
    void swapsCrossConferenceHomeCourtNextSeason() {
        var scheduler = new RegularSeasonScheduler();
        var first = scheduler.generate(teams(), 2019);
        var next = scheduler.generate(teams(), 2020);
        for (String east : EAST) for (String west : WEST) {
            boolean firstEastHome = first.stream().anyMatch(g -> g.homeTeam().equals(east) && g.awayTeam().equals(west));
            boolean nextEastHome = next.stream().anyMatch(g -> g.homeTeam().equals(east) && g.awayTeam().equals(west));
            assertThat(nextEastHome).isNotEqualTo(firstEastHome);
        }
    }

    private static List<RegularSeasonScheduler.TeamInfo> teams() {
        List<RegularSeasonScheduler.TeamInfo> result = new ArrayList<>();
        EAST.forEach(code -> result.add(new RegularSeasonScheduler.TeamInfo(code, "EAST")));
        WEST.forEach(code -> result.add(new RegularSeasonScheduler.TeamInfo(code, "WEST")));
        return result;
    }
    private static List<String> all() { return java.util.stream.Stream.concat(EAST.stream(), WEST.stream()).toList(); }
    private static boolean sameConference(String a, String b) { return EAST.contains(a) == EAST.contains(b); }
    private static String unordered(String a, String b) { return a.compareTo(b) < 0 ? a + ":" + b : b + ":" + a; }
}
