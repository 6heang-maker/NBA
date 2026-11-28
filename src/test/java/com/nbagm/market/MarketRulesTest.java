package com.nbagm.market;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.*;
import com.nbagm.market.ClubBudget.Violation;
import com.nbagm.market.TradeValues.Direction;
import com.nbagm.season.SeasonRules;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class MarketRulesTest {
    @Test
    void allFourSeasonsUseTheirOwnHardCapsAndInclusiveTradeWindows() {
        long[] caps = {101_869_000, 109_140_000, 109_140_000, 112_414_000};
        String[] deadlines = {"2019-02-07", "2020-02-06", "2021-03-25", "2022-02-10"};
        for (int i = 0; i < caps.length; i++) {
            var rules = SeasonRules.forYear(2019 + i);
            assertThat(rules.salaryCap()).isEqualTo(caps[i]);
            assertThat(rules.tradeDeadline()).isEqualTo(LocalDate.parse(deadlines[i]));
            assertThat(rules.tradesOpen(SeasonPhase.REGULAR_SEASON, rules.openingDay())).isTrue();
            assertThat(rules.tradesOpen(SeasonPhase.REGULAR_SEASON, rules.openingDay().minusDays(1))).isFalse();
            assertThat(rules.tradesOpen(SeasonPhase.REGULAR_SEASON, rules.tradeDeadline())).isTrue();
            assertThat(rules.tradesOpen(SeasonPhase.REGULAR_SEASON, rules.tradeDeadline().plusDays(1))).isFalse();
            assertThat(rules.tradesOpen(SeasonPhase.PLAYOFFS, rules.tradeDeadline())).isFalse();
        }
    }

    @Test
    void capAndRosterProjectionCountsPendingDollarsAndSlotsExactly() {
        var budget = new ClubBudget(101_869_000, 100_000_000, 1_869_000, 14, 1);
        assertThat(budget.capRoom()).isZero();
        assertThat(budget.violations()).isEmpty();
        assertThat(budget.project(1, 1).violations())
                .containsExactly(Violation.HARD_CAP, Violation.ROSTER_MAXIMUM);
        assertThat(budget.project(-15_000_000, -5).violations()).containsExactly(Violation.ROSTER_MINIMUM);
        var signing = budget.reserve(-1_869_000, -1).project(1_869_000, 1);
        assertThat(signing.violations()).isEmpty();
        assertThat(signing.payroll()).isEqualTo(101_869_000);
        assertThat(signing.rosterSize()).isEqualTo(15);
    }

    @Test
    void playerValueReflectsYouthUpsideFitAndCostAcrossYears() {
        var prospect = player("prospect", 20, 73, 88, 5_000_000, 2021);
        var expensive = player("expensive", 20, 73, 88, 30_000_000, 2021);
        var shorter = player("shorter", 20, 73, 88, 30_000_000, 2019);
        var veteran = player("veteran", 32, 78, 78, 5_000_000, 2021);
        var deepRoster = List.of(veteran, player("guard-2", 23, 76, 77, 5_000_000, 2021),
                player("guard-3", 24, 74, 76, 4_000_000, 2020));
        assertThat(value(prospect)).isGreaterThan(value(veteran)).isGreaterThan(value(expensive));
        assertThat(value(expensive)).isLessThan(value(shorter));
        assertThat(TradeValues.player(prospect, deepRoster, Direction.REBUILD, 2019))
                .isLessThan(value(prospect));
        assertThat(TradeValues.player(prospect, List.of(), Direction.REBUILD, 2019))
                .isGreaterThan(TradeValues.player(prospect, List.of(), Direction.CONTEND, 2019));
    }

    @Test
    void earlyFirstRoundPickBeatsLateOrDistantPickAndOriginalClubStaysFixed() {
        var first = pick(2019, 1);
        var second = pick(2019, 2);
        var distant = pick(2021, 1);
        LocalDate date = LocalDate.of(2019, 2, 7);
        double early = TradeValues.pick(first, 2, date, Direction.BALANCED);
        assertThat(early)
                .isGreaterThan(TradeValues.pick(first, 28, date, Direction.BALANCED))
                .isGreaterThan(TradeValues.pick(second, 32, date, Direction.BALANCED))
                .isGreaterThan(TradeValues.pick(distant, 2, date, Direction.BALANCED));
        first.transferTo("NYK");
        assertThat(first.getOriginalTeam()).isEqualTo("ATL");
        assertThat(first.getOwnerTeam()).isEqualTo("NYK");
        assertThat(TradeValues.projectedPick(second, 2)).isEqualTo(32);
    }

    private static GamePick pick(int year, int round) {
        return new GamePick(new SaveGame("owner", "BOS"),
                new DraftPick(new Catalog.PickTransfer(year, round, "ATL", "BOS")));
    }

    private static double value(GamePlayer player) {
        return TradeValues.player(player, List.of(), Direction.REBUILD, 2019);
    }

    private static GamePlayer player(String name, int age, int overall, int potential, long salary, int year) {
        var ratings = new Ratings(overall, potential, 60, 60, 60, 60, 60, 60, 60, 60, 60, 60, 60);
        return new GamePlayer(new SaveGame("owner", "ATL"),
                new Player(new Catalog.Player(name, name, age, "PG", 75, 190, ratings, salary, year,
                        "ATL", "ROSTER", 2019)), salary);
    }
}
