package com.nbagm.season;

import com.nbagm.entity.SeasonPhase;
import java.time.LocalDate;
import java.util.Map;

public record SeasonRules(long salaryCap, LocalDate openingDay, LocalDate tradeDeadline,
                          LocalDate regularEnd, LocalDate playoffStart, LocalDate draftDay) {
    public static final int FIRST_YEAR = 2019;
    public static final int LAST_YEAR = 2022;
    private static final Map<Integer, SeasonRules> SEASONS = Map.of(
            2019, rules(101_869_000, "2018-10-16", "2019-02-07", "2019-04-10", "2019-04-13", "2019-06-20"),
            2020, rules(109_140_000, "2019-10-22", "2020-02-06", "2020-08-14", "2020-08-17", "2020-11-18"),
            2021, rules(109_140_000, "2020-12-22", "2021-03-25", "2021-05-16", "2021-05-22", "2021-07-29"),
            2022, rules(112_414_000, "2021-10-19", "2022-02-10", "2022-04-10", "2022-04-16", null));

    private static SeasonRules rules(long cap, String opening, String deadline, String end, String playoffs, String draft) {
        return new SeasonRules(cap, LocalDate.parse(opening), LocalDate.parse(deadline), LocalDate.parse(end),
                LocalDate.parse(playoffs), draft == null ? null : LocalDate.parse(draft));
    }

    public static SeasonRules forYear(int seasonEndYear) {
        SeasonRules rules = SEASONS.get(seasonEndYear);
        if (rules == null) throw new IllegalArgumentException("No league rules for " + seasonEndYear);
        return rules;
    }

    public boolean tradesOpen(SeasonPhase phase, LocalDate date) {
        return phase == SeasonPhase.OFFSEASON
                || phase == SeasonPhase.REGULAR_SEASON && !date.isBefore(openingDay) && !date.isAfter(tradeDeadline);
    }

    public static long planningCap(int year) { return forYear(Math.min(year, LAST_YEAR)).salaryCap(); }
}
