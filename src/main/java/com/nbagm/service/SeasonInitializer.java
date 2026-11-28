package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.*;
import com.nbagm.season.RegularSeasonScheduler;
import com.nbagm.season.SeasonRules;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class SeasonInitializer {
    private final TeamRepository teams;
    private final ScheduledGameRepository schedule;
    private final SeasonTeamRepository seasonTeams;
    private final GameMatchRepository matches;
    private final RegularSeasonScheduler scheduler = new RegularSeasonScheduler();

    public SeasonInitializer(TeamRepository teams, ScheduledGameRepository schedule,
                             SeasonTeamRepository seasonTeams, GameMatchRepository matches) {
        this.teams = teams; this.schedule = schedule; this.seasonTeams = seasonTeams;
        this.matches = matches;
    }

    public void ensureInitialized(SaveGame save) {
        int year = save.getSeasonEndYear();
        long gameCount = schedule.countBySaveIdAndSeasonEndYearAndMatchType(save.getId(), year, MatchType.REGULAR_SEASON);
        long teamCount = seasonTeams.countBySaveId(save.getId());
        if (gameCount == 645 && teamCount == 30) return;
        if (gameCount != 0 || teamCount != 0 && teamCount != 30) {
            throw new IllegalStateException("Season initialization is incomplete");
        }
        List<Team> teamList = teams.findAll().stream().sorted(Comparator.comparing(Team::getCode)).toList();
        if (teamCount == 0) {
            List<String> lottery = new ArrayList<>(teamList.stream().map(Team::getCode).toList());
            Collections.shuffle(lottery, new Random(save.getId().getMostSignificantBits()
                    ^ save.getId().getLeastSignificantBits()));
            Map<String, Integer> order = new HashMap<>();
            for (int i = 0; i < lottery.size(); i++) order.put(lottery.get(i), i + 1);
            seasonTeams.saveAll(teamList.stream().map(team -> new SeasonTeam(save, team, order.get(team.getCode()))).toList());
        } else {
            seasonTeams.findBySaveIdOrderByConferenceAscTeamCodeAsc(save.getId()).forEach(team -> team.setPlayoffSeed(null));
        }

        List<RegularSeasonScheduler.TeamInfo> inputs = teamList.stream()
                .map(team -> new RegularSeasonScheduler.TeamInfo(team.getCode(), team.getConference())).toList();
        Set<String> occupied = (year == 2019 ? matches.findBySaveIdOrderByCompletedAtDesc(save.getId()).stream()
                .map(match -> match.getGameDate() + ":" + match.getHomeTeamCode() + ":" + match.getAwayTeamCode())
                .collect(java.util.stream.Collectors.toSet()) : Set.of());
        var opening = year == 2019 ? SeasonRules.forYear(year).openingDay() : save.getGameDate();
        schedule.saveAll(scheduler.generate(inputs, year, opening).stream()
                .map(plan -> new ScheduledGame(save,
                        occupied.contains(plan.date() + ":" + plan.homeTeam() + ":" + plan.awayTeam())
                                ? plan.date().plusDays(1) : plan.date(), plan.homeTeam(), plan.awayTeam(),
                        MatchType.REGULAR_SEASON, plan.round(), null, 0)).toList());
    }
}
