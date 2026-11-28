package com.nbagm.market;

import com.nbagm.entity.GamePick;
import com.nbagm.entity.GamePlayer;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class TradeValues {
    private TradeValues() {}

    public enum Direction { CONTEND, BALANCED, REBUILD }

    public static double player(GamePlayer player, List<GamePlayer> roster, Direction direction, int year) {
        int overall = player.getRatings().overall();
        int upside = Math.max(0, player.getRatings().potential() - overall);
        int age = player.getAge();
        double value = 10 + 1.2 * (overall - 45) + .9 * upside
                + 1.3 * Math.max(0, 27 - age) - 1.1 * Math.max(0, age - 30);

        long fairSalary = fairSalary(overall);
        int additionalYears = Math.clamp(player.remainingYears(year) - 1, 0, 4);
        double surplus = Math.clamp((fairSalary - player.getSalary()) / 1_000_000.0 * .8, -35, 18);
        value += surplus * (1 + .18 * additionalYears);
        value += positionWeight(player.getPosition()) + 10 * positionNeed(roster, player.getPosition(), player.getId());
        value += switch (direction) {
            case CONTEND -> .35 * (overall - 65) - .20 * upside;
            case REBUILD -> .50 * upside + 1.6 * Math.max(0, 26 - age) - .8 * Math.max(0, age - 27);
            case BALANCED -> 0;
        };
        return Math.max(1, value);
    }

    public static long fairSalary(int overall) {
        long aboveReplacement = Math.max(0, overall - 49);
        return Math.max(900_000, 18_000L * aboveReplacement * aboveReplacement);
    }

    public static double positionNeed(List<GamePlayer> roster, String position, Long excludedId) {
        Set<String> roles = roles(position);
        return roles.stream().mapToDouble(role -> {
            double depth = roster.stream().filter(player -> excludedId == null || !Objects.equals(player.getId(), excludedId))
                    .filter(player -> roles(player.getPosition()).contains(role))
                    .mapToDouble(player -> Math.clamp((player.getRatings().overall() - 52) / 20.0, 0, 1))
                    .sum();
            return Math.clamp(1 - depth / 2.4, 0, 1);
        }).max().orElse(0);
    }

    private static int positionWeight(String position) {
        return position.equals("PG") || position.equals("C") ? 3 : 1;
    }

    private static Set<String> roles(String position) {
        return switch (position) {
            case "G" -> Set.of("PG", "SG");
            case "F" -> Set.of("SF", "PF");
            case "GF", "FG" -> Set.of("SG", "SF");
            case "FC", "CF" -> Set.of("PF", "C");
            default -> Set.of(position);
        };
    }

    public static int projectedPick(GamePick pick, int projectedOriginalTeamRank) {
        return pick.getPickNumber() == null
                ? projectedOriginalTeamRank + (pick.getDraftRound() - 1) * 30 : pick.getPickNumber();
    }

    public static double pick(GamePick pick, int projectedPick, LocalDate date, Direction direction) {
        int slot = Math.clamp(projectedPick - (pick.getDraftRound() - 1) * 30, 1, 30);
        double base = pick.getDraftRound() == 1 ? 78 - 1.45 * (slot - 1) : 25 - .45 * (slot - 1);
        long days = Math.max(0, ChronoUnit.DAYS.between(date, LocalDate.of(pick.getDraftYear(), 6, 30)));
        double timeDiscount = 1 + .22 * (days / 365.25);
        double preference = switch (direction) {
            case CONTEND -> .90;
            case REBUILD -> 1.18;
            case BALANCED -> 1;
        };
        return base * preference / timeDiscount;
    }
}
