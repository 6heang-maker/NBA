package com.nbagm.season;

import com.nbagm.dto.Catalog;
import com.nbagm.market.ContractTerms;
import com.nbagm.market.TradeValues.Direction;
import java.util.*;

public final class DraftRules {
    private DraftRules() {}

    /** The original regular-season order is worst first. Each winner is removed before the next draw. */
    public static List<String> firstRound(List<String> worstFirst, Set<String> lotteryTeams, Random random) {
        if (worstFirst.size() != 30 || new HashSet<>(worstFirst).size() != 30 || lotteryTeams.size() != 14
                || !worstFirst.containsAll(lotteryTeams)) {
            throw new IllegalArgumentException("A draft needs 30 clubs and 14 lottery clubs");
        }
        List<String> weakToStrong = worstFirst.stream().filter(lotteryTeams::contains).toList();
        Map<String, Integer> tickets = new LinkedHashMap<>();
        for (int i = 0; i < weakToStrong.size(); i++) tickets.put(weakToStrong.get(i), 14 - i);
        List<String> firstRound = new ArrayList<>();
        for (int slot = 0; slot < 4; slot++) {
            int draw = random.nextInt(tickets.values().stream().mapToInt(Integer::intValue).sum());
            String winner = null;
            for (var ticket : tickets.entrySet()) {
                draw -= ticket.getValue();
                if (draw < 0) {
                    winner = ticket.getKey();
                    break;
                }
            }
            firstRound.add(winner);
            tickets.remove(winner);
        }
        firstRound.addAll(tickets.keySet());
        worstFirst.stream().filter(team -> !lotteryTeams.contains(team)).forEach(firstRound::add);
        return List.copyOf(firstRound);
    }

    public static ContractTerms rookieTerms(int pick) {
        if (pick < 1 || pick > 60) throw new IllegalArgumentException("Invalid pick");
        return pick <= 30 ? new ContractTerms(6_000_000 - 160_000L * (pick - 1), 3)
                : new ContractTerms(1_000_000 - 10_000L * (pick - 31), 2);
    }

    public static double prospectValue(Catalog.Player player) {
        return player.ratings().overall() + .80 * upside(player) + .8 * Math.max(0, 24 - player.age());
    }

    public static double autoValue(Catalog.Player player, double need, Direction direction, double jitter) {
        double fit = switch (direction) {
            case CONTEND -> .5 * (player.ratings().overall() - 55) - .25 * upside(player);
            case REBUILD -> .65 * upside(player) + 1.1 * Math.max(0, 23 - player.age());
            case BALANCED -> 0;
        };
        return prospectValue(player) + 10 * need + fit + jitter;
    }

    private static int upside(Catalog.Player player) {
        return Math.max(0, player.ratings().potential() - player.ratings().overall());
    }
}
