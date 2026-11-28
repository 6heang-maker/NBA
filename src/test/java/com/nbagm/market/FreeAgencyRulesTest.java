package com.nbagm.market;

import com.nbagm.entity.FreeAgentOffer;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class FreeAgencyRulesTest {
    @Test
    void scoresLengthAndSalaryAndBreaksTiesInOrder() {
        LocalDate opening = LocalDate.of(2018, 10, 16);
        var shortHighSalary = offer("SAS", 6_000_000, 1, opening.plusDays(1));
        var longLowSalary = offer("ATL", 3_000_000, 3, opening);
        var sameLater = offer("BOS", 3_000_000, 3, opening.plusDays(1));
        var sameEarlier = offer("BKN", 3_000_000, 3, opening);
        var bestGuarantee = offer("UTA", 3_000_000, 4, opening.plusDays(2));
        assertThat(List.of(sameLater, sameEarlier, bestGuarantee, longLowSalary, shortHighSalary).stream()
                .sorted(FreeAgencyRules.BY_PLAYER_PREFERENCE).toList())
                .containsExactly(bestGuarantee, shortHighSalary, longLowSalary, sameEarlier, sameLater);
        assertThat(FreeAgencyRules.score(112_414_000, 4)).isEqualTo(562_070_000);
        assertThat(new ContractTerms(800_000, 4).isValid()).isTrue();
        assertThat(new ContractTerms(-1, 1).isValid()).isFalse();
        assertThat(new ContractTerms(800_000, 5).isValid()).isFalse();
    }

    private static FreeAgentOffer offer(String team, long salary, int years, LocalDate date) {
        return new FreeAgentOffer(null, team, salary, years, date, 2019);
    }
}
