package com.nbagm.service;

import com.nbagm.season.SeasonRules;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class AutomaticTradeServiceTest {
    @Test
    void attemptsGetCloserAndLargerNearDeadlineAndStopAfterwards() {
        var rules = SeasonRules.forYear(2019);
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.openingDay())).isZero();
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.openingDay().plusDays(13))).isZero();
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.openingDay().plusDays(14))).isEqualTo(12);
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.tradeDeadline().minusDays(3))).isEqualTo(32);
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.tradeDeadline())).isEqualTo(32);
        assertThat(AutomaticTradeService.pairsToTry(rules, rules.tradeDeadline().plusDays(1))).isZero();
    }
}
