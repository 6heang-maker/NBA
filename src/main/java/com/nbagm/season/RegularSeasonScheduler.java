package com.nbagm.season;

import java.time.LocalDate;
import java.util.*;

/** Creates 43 conflict-free rounds: 28 conference games and 15 cross-conference games per team. */
public class RegularSeasonScheduler {
    public record TeamInfo(String code, String conference) {}
    public record GamePlan(LocalDate date, int round, String homeTeam, String awayTeam) {}
    private record Pair(String first, String second) {}
    private record ConferenceRound(List<Pair> games, String bye) {}

    public List<GamePlan> generate(List<TeamInfo> teams, int seasonEndYear) {
        return generate(teams, seasonEndYear, SeasonRules.forYear(seasonEndYear).openingDay());
    }

    public List<GamePlan> generate(List<TeamInfo> teams, int seasonEndYear, LocalDate opening) {
        List<String> east = conference(teams, "EAST");
        List<String> west = conference(teams, "WEST");
        if (east.size() != 15 || west.size() != 15 || teams.size() != 30) {
            throw new IllegalArgumentException("Schedule requires two conferences of 15 unique teams");
        }
        List<ConferenceRound> eastRounds = roundRobin(east);
        List<ConferenceRound> westRounds = roundRobin(west);
        List<List<Pair>> rounds = new ArrayList<>();
        Set<String> usedCross = new HashSet<>();

        for (int leg = 0; leg < 2; leg++) {
            for (int r = 0; r < 15; r++) {
                ConferenceRound er = eastRounds.get(r);
                int westRoundIndex = (r + leg) % 15;
                ConferenceRound wr = westRounds.get(westRoundIndex);
                List<Pair> games = new ArrayList<>();
                for (Pair pair : er.games()) games.add(leg == 0 ? orient(pair, r) : reverse(orient(pair, r)));
                for (Pair pair : wr.games()) games.add(leg == 0 ? orient(pair, westRoundIndex + 1)
                        : reverse(orient(pair, westRoundIndex + 1)));
                Pair cross = crossOrientation(er.bye(), wr.bye(), east, west, seasonEndYear);
                games.add(cross);
                usedCross.add(crossKey(er.bye(), wr.bye()));
                rounds.add(games);
            }
        }

        Map<String, Set<String>> remaining = new LinkedHashMap<>();
        for (String e : east) {
            Set<String> opponents = new LinkedHashSet<>(west);
            opponents.removeIf(w -> usedCross.contains(crossKey(e, w)));
            remaining.put(e, opponents);
        }
        for (int r = 0; r < 13; r++) {
            Map<String, String> westToEast = perfectMatching(east, remaining);
            List<Pair> games = new ArrayList<>();
            westToEast.forEach((w, e) -> {
                games.add(crossOrientation(e, w, east, west, seasonEndYear));
                remaining.get(e).remove(w);
            });
            rounds.add(games);
        }
        if (rounds.size() != 43 || rounds.stream().anyMatch(round -> round.size() != 15)) {
            throw new IllegalStateException("Expected 43 complete rounds");
        }

        Collections.shuffle(rounds, new Random(31L * seasonEndYear));
        List<LocalDate> days = opening.datesUntil(SeasonRules.forYear(seasonEndYear).regularEnd().plusDays(1))
                .filter(date -> seasonEndYear != 2020 || date.isBefore(LocalDate.of(2020, 3, 12))
                        || !date.isBefore(LocalDate.of(2020, 7, 30))).toList();
        if (days.size() < rounds.size()) throw new IllegalArgumentException("Calendar needs 43 available game days");
        List<GamePlan> result = new ArrayList<>();
        for (int round = 0; round < rounds.size(); round++) {
            LocalDate date = days.get((int) Math.round(round * (days.size() - 1) / 42.0));
            for (Pair pair : rounds.get(round)) {
                result.add(new GamePlan(date, round + 1, pair.first(), pair.second()));
            }
        }
        return List.copyOf(result);
    }

    private static List<String> conference(List<TeamInfo> teams, String conference) {
        return teams.stream().filter(team -> conference.equals(team.conference())).map(TeamInfo::code)
                .distinct().sorted().toList();
    }

    private static List<ConferenceRound> roundRobin(List<String> teams) {
        List<String> rotation = new ArrayList<>(teams);
        rotation.add(null);
        List<ConferenceRound> rounds = new ArrayList<>();
        for (int round = 0; round < 15; round++) {
            List<Pair> games = new ArrayList<>();
            String bye = null;
            for (int i = 0; i < 8; i++) {
                String a = rotation.get(i), b = rotation.get(15 - i);
                if (a == null) bye = b;
                else if (b == null) bye = a;
                else games.add(new Pair(a, b));
            }
            rounds.add(new ConferenceRound(games, bye));
            String last = rotation.removeLast();
            rotation.add(1, last);
        }
        return rounds;
    }

    private static Pair orient(Pair pair, int value) {
        return value % 2 == 0 ? pair : reverse(pair);
    }
    private static Pair reverse(Pair pair) { return new Pair(pair.second(), pair.first()); }

    private static Pair crossOrientation(String eastTeam, String westTeam, List<String> east,
                                         List<String> west, int seasonEndYear) {
        boolean eastHome = (east.indexOf(eastTeam) + west.indexOf(westTeam) + seasonEndYear) % 2 == 0;
        return eastHome ? new Pair(eastTeam, westTeam) : new Pair(westTeam, eastTeam);
    }

    private static String crossKey(String east, String west) { return east + ":" + west; }

    private static Map<String, String> perfectMatching(List<String> east,
                                                        Map<String, Set<String>> available) {
        Map<String, String> westToEast = new LinkedHashMap<>();
        for (String e : east) {
            if (!augment(e, new HashSet<>(), westToEast, available)) {
                throw new IllegalStateException("Could not decompose cross-conference schedule");
            }
        }
        return westToEast;
    }

    private static boolean augment(String east, Set<String> visited, Map<String, String> westToEast,
                                   Map<String, Set<String>> available) {
        for (String west : available.get(east)) {
            if (!visited.add(west)) continue;
            String previous = westToEast.get(west);
            if (previous == null || augment(previous, visited, westToEast, available)) {
                westToEast.put(west, east);
                return true;
            }
        }
        return false;
    }
}
