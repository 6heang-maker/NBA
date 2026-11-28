package com.nbagm.entity;

import com.nbagm.season.SeasonRules;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "game_match", uniqueConstraints = @UniqueConstraint(
        columnNames = {"save_id", "game_date", "home_team_code", "away_team_code", "match_type"}))
public class GameMatch {
    @Id
    private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @Column(name = "game_date", nullable = false)
    private LocalDate gameDate;
    @Column(name = "home_team_code", nullable = false)
    private String homeTeamCode;
    @Column(name = "away_team_code", nullable = false)
    private String awayTeamCode;
    private int homeScore;
    private int awayScore;
    @Column(length = 255)
    private String homePeriodScores;
    @Column(length = 255)
    private String awayPeriodScores;
    private int overtimeCount;
    private long simulationSeed;
    private Instant completedAt;
    @Enumerated(EnumType.STRING)
    @Column(name = "match_type")
    private MatchType matchType;
    private int seasonEndYear;
    private UUID scheduledGameId;
    private UUID playoffSeriesId;

    protected GameMatch() {}

    public GameMatch(SaveGame save, String homeTeamCode, String awayTeamCode, long seed,
                     int homeScore, int awayScore, List<Integer> homePeriods,
                     List<Integer> awayPeriods, int overtimeCount) {
        id = UUID.randomUUID();
        this.save = save;
        gameDate = practiceDate(save.getSeasonEndYear());
        matchType = MatchType.PRACTICE;
        seasonEndYear = save.getSeasonEndYear();
        this.homeTeamCode = homeTeamCode;
        this.awayTeamCode = awayTeamCode;
        this.simulationSeed = seed;
        this.homeScore = homeScore;
        this.awayScore = awayScore;
        homePeriodScores = join(homePeriods);
        awayPeriodScores = join(awayPeriods);
        this.overtimeCount = overtimeCount;
        completedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    public static LocalDate practiceDate(int seasonEndYear) {
        return SeasonRules.forYear(seasonEndYear).openingDay().minusDays(1);
    }

    public GameMatch(SaveGame save, ScheduledGame scheduled, long seed,
                     int homeScore, int awayScore, List<Integer> homePeriods,
                     List<Integer> awayPeriods, int overtimeCount) {
        id = UUID.randomUUID(); this.save = save; gameDate = scheduled.getGameDate();
        homeTeamCode = scheduled.getHomeTeamCode(); awayTeamCode = scheduled.getAwayTeamCode();
        matchType = scheduled.getMatchType(); seasonEndYear = scheduled.getSeasonEndYear();
        scheduledGameId = scheduled.getId(); playoffSeriesId = scheduled.getPlayoffSeriesId();
        simulationSeed = seed; this.homeScore = homeScore; this.awayScore = awayScore;
        homePeriodScores = join(homePeriods); awayPeriodScores = join(awayPeriods);
        this.overtimeCount = overtimeCount;
        completedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
    }

    private static String join(List<Integer> scores) {
        return scores.stream().map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("");
    }

    private static List<Integer> split(String scores) {
        return Arrays.stream(scores.split(",")).filter(value -> !value.isBlank())
                .map(Integer::parseInt).toList();
    }

    public UUID getId() { return id; }
    public LocalDate getGameDate() { return gameDate; }
    public String getHomeTeamCode() { return homeTeamCode; }
    public String getAwayTeamCode() { return awayTeamCode; }
    public int getHomeScore() { return homeScore; }
    public int getAwayScore() { return awayScore; }
    public List<Integer> getHomePeriodScores() { return split(homePeriodScores); }
    public List<Integer> getAwayPeriodScores() { return split(awayPeriodScores); }
    public int getOvertimeCount() { return overtimeCount; }
    public long getSimulationSeed() { return simulationSeed; }
    public Instant getCompletedAt() { return completedAt; }
    public MatchType getMatchType() { return matchType == null ? MatchType.PRACTICE : matchType; }
    public int getSeasonEndYear() { return seasonEndYear; }
    public UUID getScheduledGameId() { return scheduledGameId; }
    public UUID getPlayoffSeriesId() { return playoffSeriesId; }
}
