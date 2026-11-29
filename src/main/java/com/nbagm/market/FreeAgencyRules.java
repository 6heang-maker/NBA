package com.nbagm.market;

import com.nbagm.entity.FreeAgentOffer;
import com.nbagm.entity.GamePlayer;
import java.util.Comparator;

public final class FreeAgencyRules {
    public static final int OFFER_PERIOD_DAYS = 3;
    public static final long MIN_ANNUAL_SALARY = 800_000;
    public static final int MIN_YEARS = 1;
    public static final int MAX_YEARS = 4;

    private FreeAgencyRules() {}

    public static long minimumAnnualSalary(GamePlayer player) {
        int overall = player.getRatings().overall();
        int upside = Math.max(0, player.getRatings().potential() - overall);
        return MIN_ANNUAL_SALARY + 110_000L * Math.max(0, overall - 56)
                + (player.getAge() <= 25 ? 45_000L * upside : 0);
    }

    public static long score(long annualSalary, int years) {
        return annualSalary * (years + 1L);
    }

    public static final Comparator<FreeAgentOffer> BY_PLAYER_PREFERENCE = Comparator
            .comparingLong((FreeAgentOffer offer) -> score(offer.getAnnualSalary(), offer.getContractYears())).reversed()
            .thenComparing(Comparator.comparingLong(FreeAgentOffer::getAnnualSalary).reversed())
            .thenComparing(FreeAgentOffer::getProposedOn)
            .thenComparing(FreeAgentOffer::getTeamCode);
}
