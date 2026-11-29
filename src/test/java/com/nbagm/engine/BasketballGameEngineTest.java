package com.nbagm.engine;

import com.nbagm.entity.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class BasketballGameEngineTest {
    @Test
    void createsInternallyConsistentBoxScoreAndExactMinutes() {
        var result = new BasketballGameEngine(42).simulate(team("HOME", 1, 72, standard()),
                team("AWAY", 101, 68, standard()));

        assertThat(result.homePeriodScores()).hasSize(4 + result.overtimeCount());
        assertThat(result.awayPeriodScores()).hasSize(4 + result.overtimeCount());
        assertThat(result.homePeriodScores()).hasSameSizeAs(result.awayPeriodScores());
        assertThat(result.homePeriodScores().stream().mapToInt(Integer::intValue).sum()).isEqualTo(result.homeScore());
        assertThat(result.awayPeriodScores().stream().mapToInt(Integer::intValue).sum()).isEqualTo(result.awayScore());
        assertThat(result.homeScore()).isNotEqualTo(result.awayScore());
        assertTeam(result, 1, result.homeScore());
        assertTeam(result, 101, result.awayScore());
    }

    @Test
    void strongerTeamWinsClearlyMoreOften() {
        int wins = 0;
        int games = 300;
        for (int seed = 1; seed <= games; seed++) {
            var result = new BasketballGameEngine(seed).simulate(team("STRONG", 1, 82, standard()),
                    team("WEAK", 101, 56, standard()));
            if (result.homeScore() > result.awayScore()) wins++;
        }
        assertThat(wins).isGreaterThan(225);
    }

    @Test
    void ratingsAndFeaturedTacticChangeIndividualProduction() {
        long starPoints = 0;
        long lastBenchPoints = 0;
        var featured = new BasketballGameEngine.TacticInput(OffenseStyle.FEATURED,
                DefenseStyle.NORMAL, PaceStyle.NORMAL, 1L);
        for (int seed = 1; seed <= 160; seed++) {
            var result = new BasketballGameEngine(seed).simulate(team("HOME", 1, 76, featured),
                    team("AWAY", 101, 70, standard()));
            starPoints += result.playerResults().get(1L).points();
            lastBenchPoints += result.playerResults().get(10L).points();
        }
        assertThat(starPoints).isGreaterThan(lastBenchPoints * 5);
    }

    @Test
    void tacticsAlterShotProfileAndGameSpeed() {
        long threePointAttempts = 0;
        long insideAttempts = 0;
        long fastFieldGoalAttempts = 0;
        long slowFieldGoalAttempts = 0;
        var three = new BasketballGameEngine.TacticInput(OffenseStyle.THREE_POINT,
                DefenseStyle.NORMAL, PaceStyle.NORMAL, null);
        var inside = new BasketballGameEngine.TacticInput(OffenseStyle.INSIDE,
                DefenseStyle.NORMAL, PaceStyle.NORMAL, null);
        var fast = new BasketballGameEngine.TacticInput(OffenseStyle.BALANCED,
                DefenseStyle.NORMAL, PaceStyle.FAST, null);
        var slow = new BasketballGameEngine.TacticInput(OffenseStyle.BALANCED,
                DefenseStyle.NORMAL, PaceStyle.SLOW, null);
        for (int seed = 1; seed <= 180; seed++) {
            var outsideGame = new BasketballGameEngine(seed).simulate(team("HOME", 1, 70, three),
                    team("AWAY", 101, 70, standard()));
            var insideGame = new BasketballGameEngine(seed).simulate(team("HOME", 1, 70, inside),
                    team("AWAY", 101, 70, standard()));
            threePointAttempts += sum(outsideGame, 1, true);
            insideAttempts += sum(insideGame, 1, true);

            var fastGame = new BasketballGameEngine(seed).simulate(team("HOME", 1, 70, fast),
                    team("AWAY", 101, 70, fast));
            var slowGame = new BasketballGameEngine(seed).simulate(team("HOME", 1, 70, slow),
                    team("AWAY", 101, 70, slow));
            fastFieldGoalAttempts += sum(fastGame, 1, false) + sum(fastGame, 101, false);
            slowFieldGoalAttempts += sum(slowGame, 1, false) + sum(slowGame, 101, false);
        }
        assertThat(threePointAttempts).isGreaterThan((long) (insideAttempts * 1.55));
        assertThat(fastFieldGoalAttempts).isGreaterThan((long) (slowFieldGoalAttempts * 1.08));
    }

    @Test
    void scoresStayInPlausibleRangeAndOvertimeRepeatsUntilWinner() {
        int total = 0;
        int fieldGoalsMade = 0;
        int fieldGoalsAttempted = 0;
        BasketballGameEngine.Result overtime = null;
        for (int seed = 1; seed <= 500; seed++) {
            var result = new BasketballGameEngine(seed).simulate(team("HOME", 1, 70, standard()),
                    team("AWAY", 101, 70, standard()));
            if (seed <= 200) {
                total += result.homeScore() + result.awayScore();
                fieldGoalsMade += result.playerResults().values().stream()
                        .mapToInt(BasketballGameEngine.PlayerResult::fieldGoalsMade).sum();
                fieldGoalsAttempted += result.playerResults().values().stream()
                        .mapToInt(BasketballGameEngine.PlayerResult::fieldGoalsAttempted).sum();
            }
            if (result.overtimeCount() > 0 && overtime == null) overtime = result;
        }
        assertThat(total / 400.0).isBetween(85.0, 125.0);
        assertThat(fieldGoalsMade / (double) fieldGoalsAttempted).isBetween(.38, .58);
        assertThat(overtime).isNotNull();
        assertThat(overtime.homePeriodScores()).hasSize(4 + overtime.overtimeCount());
        assertThat(overtime.homeScore()).isNotEqualTo(overtime.awayScore());
        assertTeam(overtime, 1, overtime.homeScore());
        assertTeam(overtime, 101, overtime.awayScore());
    }

    @Test
    void overtimeUsesReservesWhenStartersHaveAlreadyPlayedFortyMinutes() {
        var home = cappedStarters(team("HOME", 1, 70, standard()));
        var away = cappedStarters(team("AWAY", 101, 70, standard()));
        var overtime = java.util.stream.IntStream.rangeClosed(1, 500)
                .mapToObj(seed -> new BasketballGameEngine(seed).simulate(home, away))
                .filter(result -> result.overtimeCount() > 0).findFirst().orElseThrow();

        assertThat(overtime.playerResults().values()).allSatisfy(player -> {
            if (player.starter()) assertThat(player.secondsPlayed()).isEqualTo(40 * 60);
            else assertThat(player.secondsPlayed()).isEqualTo((8 + 5 * overtime.overtimeCount()) * 60);
        });
        assertTeam(overtime, 1, overtime.homeScore());
        assertTeam(overtime, 101, overtime.awayScore());
    }

    private static BasketballGameEngine.TeamInput cappedStarters(BasketballGameEngine.TeamInput team) {
        var players = team.players().stream().map(player -> new BasketballGameEngine.PlayerInput(
                player.id(), player.name(), player.position(), player.ratings(), player.starter(),
                player.starter() ? 40 : 8)).toList();
        return new BasketballGameEngine.TeamInput(team.code(), players, team.tactic());
    }

    private static void assertTeam(BasketballGameEngine.Result result, long firstId, int teamScore) {
        var teamStats = java.util.stream.LongStream.range(firstId, firstId + 10)
                .mapToObj(id -> result.playerResults().get(id)).toList();
        int expectedSeconds = 14_400 + result.overtimeCount() * 1_500;
        assertThat(teamStats).allMatch(Objects::nonNull);
        assertThat(teamStats.stream().mapToInt(BasketballGameEngine.PlayerResult::secondsPlayed).sum())
                .isEqualTo(expectedSeconds);
        assertThat(teamStats.stream().mapToInt(BasketballGameEngine.PlayerResult::points).sum())
                .isEqualTo(teamScore);
        assertThat(teamStats).allSatisfy(stat -> {
            assertThat(stat.points()).isEqualTo((stat.fieldGoalsMade() - stat.threePointersMade()) * 2
                    + stat.threePointersMade() * 3 + stat.freeThrowsMade());
            assertThat(stat.fieldGoalsMade()).isLessThanOrEqualTo(stat.fieldGoalsAttempted());
            assertThat(stat.threePointersMade()).isLessThanOrEqualTo(stat.threePointersAttempted());
            assertThat(stat.freeThrowsMade()).isLessThanOrEqualTo(stat.freeThrowsAttempted());
        });
    }

    private static long sum(BasketballGameEngine.Result result, long firstId, boolean threes) {
        return java.util.stream.LongStream.range(firstId, firstId + 10)
                .map(id -> threes ? result.playerResults().get(id).threePointersAttempted()
                        : result.playerResults().get(id).fieldGoalsAttempted()).sum();
    }

    private static BasketballGameEngine.TeamInput team(String code, long firstId, int strength,
                                                        BasketballGameEngine.TacticInput tactic) {
        List<BasketballGameEngine.PlayerInput> players = new ArrayList<>();
        String[] positions = {"PG", "SG", "SF", "PF", "C"};
        for (int i = 0; i < 10; i++) {
            int rating = Math.max(35, strength - i * 2);
            if (i == 0) rating = Math.min(95, strength + 10);
            Ratings ratings = new Ratings(rating, rating + 2, rating, rating, rating, rating,
                    rating, rating, rating, rating, rating, rating, rating);
            players.add(new BasketballGameEngine.PlayerInput(firstId + i, code + i,
                    positions[i % 5], ratings, i < 5, i < 5 ? 34 : 14));
        }
        return new BasketballGameEngine.TeamInput(code, players, tactic);
    }

    private static BasketballGameEngine.TacticInput standard() {
        return new BasketballGameEngine.TacticInput(OffenseStyle.BALANCED,
                DefenseStyle.NORMAL, PaceStyle.NORMAL, null);
    }
}
