package com.nbagm.season;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.*;
import com.nbagm.market.TradeValues.Direction;
import com.nbagm.season.DevelopmentRules.Usage;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.assertThat;

class OffseasonRulesTest {
    @Test
    void lotteryAwardsFourDistinctSlotsAndWeightsTheWorstRecords() {
        var teams = IntStream.rangeClosed(1, 30).mapToObj(i -> "T" + i).toList();
        var eligible = new HashSet<>(teams.subList(0, 14));
        int worst = 0, best = 0;
        Random random = new Random(462111);
        for (int i = 0; i < 2_000; i++) {
            var order = DraftRules.firstRound(teams, eligible, random);
            assertThat(order).containsExactlyInAnyOrderElementsOf(teams);
            assertThat(order.subList(0, 4)).allMatch(eligible::contains);
            assertThat(order.subList(4, 14)).containsExactlyElementsOf(teams.subList(0, 14).stream()
                    .filter(team -> !order.subList(0, 4).contains(team)).toList());
            if (order.getFirst().equals("T1")) worst++;
            if (order.getFirst().equals("T14")) best++;
        }
        assertThat(worst).isGreaterThan(5 * best);
    }

    @Test
    void rookieScaleFallsWithPickAndUsesSeparateRoundTerms() {
        assertThat(DraftRules.rookieTerms(1).annualSalary()).isEqualTo(6_000_000);
        assertThat(DraftRules.rookieTerms(30).annualSalary()).isEqualTo(1_360_000);
        assertThat(DraftRules.rookieTerms(31).annualSalary()).isEqualTo(1_000_000);
        assertThat(DraftRules.rookieTerms(60).annualSalary()).isEqualTo(710_000);
        assertThat(DraftRules.rookieTerms(1).years()).isEqualTo(3);
        assertThat(DraftRules.rookieTerms(60).years()).isEqualTo(2);
    }

    @Test
    void usageAgeAndPotentialAffectGrowthWithBoundedRatings() {
        var start = uniform(65, 86);
        var strongForm = new Usage(85_000, 1_170, 330, 208, 23);
        var weakForm = new Usage(85_000, 200, 50, 43, 280);
        var young = DevelopmentRules.nextRatings(start, 20, strongForm, new Random(85));
        var older = DevelopmentRules.nextRatings(start, 34, strongForm, new Random(85));
        assertThat(young.overall()).isGreaterThan(older.overall());
        assertThat(young.overall()).isGreaterThan(DevelopmentRules.nextRatings(start, 20, weakForm, new Random(85)).overall());
        for (int seed = 0; seed < 200; seed++) {
            var edge = seed % 2 == 0 ? uniform(0, 90) : uniform(100, 100);
            var after = DevelopmentRules.nextRatings(edge, seed % 30 + 18, strongForm, new Random(seed));
            assertThat(after.isValid()).isTrue();
            assertThat(Math.abs(after.overall() - edge.overall())).isLessThanOrEqualTo(6);
            assertThat(Math.abs(after.inside() - edge.inside())).isLessThanOrEqualTo(5);
            assertThat(Math.abs(after.potential() - edge.potential())).isLessThanOrEqualTo(5);
        }
    }

    @Test
    void retirementConcentratesAmongOlderLowUsagePlayersWithoutContracts() {
        var ratings = uniform(63, 73);
        assertThat(DevelopmentRules.retirementChance(29, ratings, Usage.NONE, false)).isZero();
        assertThat(DevelopmentRules.retirementChance(32, ratings, Usage.NONE, false)).isLessThanOrEqualTo(.035);
        double retiredVeteran = DevelopmentRules.retirementChance(39, ratings, Usage.NONE, false);
        assertThat(retiredVeteran).isBetween(.30, .75);
        assertThat(retiredVeteran).isGreaterThan(DevelopmentRules.retirementChance(39, ratings,
                new Usage(85_000, 850, 330, 208, 23), true));
    }

    @Test
    void extensionChangesTheProjectedSalaryBeforeItChangesTheActiveContract() {
        var save = new SaveGame("key", "ATL");
        var player = new GamePlayer(save, new Player(new Catalog.Player("fixture", "Fictional", 23, "PG",
                76, 200, uniform(65, 70), 3_000_000, 2019, "ATL", "ROSTER", 2019)), 3_000_000);
        player.reserveExtension(7_000_000, 2020, 2022);
        assertThat(player.salaryInSeason(2019)).isEqualTo(3_000_000);
        assertThat(player.salaryInSeason(2020)).isEqualTo(7_000_000);
        assertThat(player.salaryInSeason(2023)).isZero();
        assertThat(player.getSalary()).isEqualTo(3_000_000);
        assertThat(player.applyExtension(2019)).isFalse();
        assertThat(player.applyExtension(2020)).isTrue();
        assertThat(player.getSalary()).isEqualTo(7_000_000);
        assertThat(player.getContractEndYear()).isEqualTo(2022);
    }

    @Test
    void theThreeDraftYearsLeadToSeparateSeasonCalendars() {
        assertThat(SeasonRules.forYear(2019).draftDay()).isEqualTo(LocalDate.of(2019, 6, 20));
        assertThat(SeasonRules.forYear(2020).draftDay()).isEqualTo(LocalDate.of(2020, 11, 18));
        assertThat(SeasonRules.forYear(2021).draftDay()).isEqualTo(LocalDate.of(2021, 7, 29));
        for (int year : new int[]{2020, 2021, 2022}) {
            assertThat(SeasonRules.forYear(year - 1).draftDay()).isBefore(SeasonRules.forYear(year).openingDay());
        }
    }

    private static Ratings uniform(int overall, int potential) {
        return new Ratings(overall, potential, overall, overall, overall, overall, overall, overall,
                overall, overall, overall, overall, overall);
    }
}
