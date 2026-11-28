package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.GameMatchRepository;
import com.nbagm.repository.SeasonTeamRepository;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class StandingsService {
    private final SeasonTeamRepository seasonTeams;
    private final GameMatchRepository matches;

    public StandingsService(SeasonTeamRepository seasonTeams, GameMatchRepository matches) {
        this.seasonTeams = seasonTeams; this.matches = matches;
    }

    public Map<String, List<StandingView>> standings(UUID saveId, int year) {
        List<SeasonTeam> entries = seasonTeams.findBySaveIdOrderByConferenceAscTeamCodeAsc(saveId);
        Map<String, MutableStanding> table = new LinkedHashMap<>();
        entries.forEach(entry -> table.put(entry.getTeamCode(), new MutableStanding(entry)));
        for (GameMatch match : matches.findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAsc(
                saveId, year, MatchType.REGULAR_SEASON)) {
            MutableStanding home = table.get(match.getHomeTeamCode());
            MutableStanding away = table.get(match.getAwayTeamCode());
            if (home == null || away == null) continue;
            boolean homeWin = match.getHomeScore() > match.getAwayScore();
            home.record(homeWin, true, home.conference.equals(away.conference),
                    match.getHomeScore(), match.getAwayScore(), away.teamCode);
            away.record(!homeWin, false, home.conference.equals(away.conference),
                    match.getAwayScore(), match.getHomeScore(), home.teamCode);
        }
        Map<String, List<StandingView>> result = new LinkedHashMap<>();
        for (String conference : List.of("EAST", "WEST")) {
            List<MutableStanding> ranked = rank(table.values().stream()
                    .filter(team -> team.conference.equals(conference)).toList());
            List<StandingView> views = new ArrayList<>();
            for (int i = 0; i < ranked.size(); i++) views.add(ranked.get(i).view(i + 1));
            result.put(conference, List.copyOf(views));
        }
        return result;
    }

    private static List<MutableStanding> rank(List<MutableStanding> input) {
        List<MutableStanding> ordered = new ArrayList<>(input);
        ordered.sort(StandingsService::compareOverallPct);
        List<MutableStanding> result = new ArrayList<>();
        int start = 0;
        while (start < ordered.size()) {
            int end = start + 1;
            while (end < ordered.size() && sameRatio(ordered.get(start).wins, ordered.get(start).games(),
                    ordered.get(end).wins, ordered.get(end).games())) end++;
            List<MutableStanding> group = new ArrayList<>(ordered.subList(start, end));
            Set<String> tied = group.stream().map(team -> team.teamCode).collect(java.util.stream.Collectors.toSet());
            group.sort((left, right) -> {
                int value = compareRatio(right.headWins(tied), right.headGames(tied),
                        left.headWins(tied), left.headGames(tied));
                if (value != 0) return value;
                value = compareRatio(right.conferenceWins, right.conferenceWins + right.conferenceLosses,
                        left.conferenceWins, left.conferenceWins + left.conferenceLosses);
                if (value != 0) return value;
                value = Integer.compare(right.pointDifferential(), left.pointDifferential());
                if (value != 0) return value;
                value = Integer.compare(right.pointsFor, left.pointsFor);
                if (value != 0) return value;
                return Integer.compare(left.lotteryOrder, right.lotteryOrder);
            });
            result.addAll(group); start = end;
        }
        return result;
    }

    private static int compareOverallPct(MutableStanding left, MutableStanding right) {
        int result = compareRatio(right.wins, right.games(), left.wins, left.games());
        return result != 0 ? result : left.teamCode.compareTo(right.teamCode);
    }
    private static int compareRatio(int aWins, int aGames, int bWins, int bGames) {
        if (aGames == 0 && bGames == 0) return 0;
        if (aGames == 0) return Integer.compare(0, bWins);
        if (bGames == 0) return Integer.compare(aWins, 0);
        return Long.compare((long) aWins * bGames, (long) bWins * aGames);
    }
    private static boolean sameRatio(int aWins, int aGames, int bWins, int bGames) {
        return compareRatio(aWins, aGames, bWins, bGames) == 0;
    }

    public record StandingView(int rank, String teamCode, String conference, int wins, int losses,
                               double winPercentage, int pointsFor, int pointsAgainst,
                               int pointDifferential, int homeWins, int homeLosses,
                               int awayWins, int awayLosses, int conferenceWins,
                               int conferenceLosses, int lotteryOrder) {}

    private static final class MutableStanding {
        private final String teamCode, conference;
        private final int lotteryOrder;
        private int wins, losses, pointsFor, pointsAgainst, homeWins, homeLosses;
        private int awayWins, awayLosses, conferenceWins, conferenceLosses;
        private final Map<String, int[]> headToHead = new HashMap<>();
        private MutableStanding(SeasonTeam team) {
            teamCode = team.getTeamCode(); conference = team.getConference(); lotteryOrder = team.getLotteryOrder();
        }
        private void record(boolean win, boolean home, boolean conferenceGame, int scored,
                            int allowed, String opponent) {
            if (win) wins++; else losses++;
            if (home && win) homeWins++; else if (home) homeLosses++;
            else if (win) awayWins++; else awayLosses++;
            if (conferenceGame && win) conferenceWins++; else if (conferenceGame) conferenceLosses++;
            pointsFor += scored; pointsAgainst += allowed;
            int[] head = headToHead.computeIfAbsent(opponent, ignored -> new int[2]);
            if (win) head[0]++; else head[1]++;
        }
        private int games() { return wins + losses; }
        private int pointDifferential() { return pointsFor - pointsAgainst; }
        private int headWins(Set<String> teams) { return teams.stream().filter(t -> !t.equals(teamCode))
                .map(headToHead::get).filter(Objects::nonNull).mapToInt(value -> value[0]).sum(); }
        private int headGames(Set<String> teams) { return teams.stream().filter(t -> !t.equals(teamCode))
                .map(headToHead::get).filter(Objects::nonNull).mapToInt(value -> value[0] + value[1]).sum(); }
        private StandingView view(int rank) {
            return new StandingView(rank, teamCode, conference, wins, losses,
                    games() == 0 ? 0 : wins / (double) games(), pointsFor, pointsAgainst,
                    pointDifferential(), homeWins, homeLosses, awayWins, awayLosses,
                    conferenceWins, conferenceLosses, lotteryOrder);
        }
    }
}
