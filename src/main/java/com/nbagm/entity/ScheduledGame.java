package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(
        columnNames = {"save_id", "game_date", "home_team_code", "away_team_code", "match_type"}))
public class ScheduledGame {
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
    @Enumerated(EnumType.STRING)
    @Column(name = "match_type", nullable = false)
    private MatchType matchType;
    private int seasonEndYear;
    private int scheduleRound;
    private UUID playoffSeriesId;
    private int seriesGameNumber;
    private UUID completedMatchId;

    protected ScheduledGame() {}

    public ScheduledGame(SaveGame save, LocalDate date, String home, String away,
                         MatchType matchType, int scheduleRound, UUID playoffSeriesId,
                         int seriesGameNumber) {
        id = UUID.randomUUID(); this.save = save; gameDate = date;
        homeTeamCode = home; awayTeamCode = away; this.matchType = matchType;
        seasonEndYear = save.getSeasonEndYear(); this.scheduleRound = scheduleRound;
        this.playoffSeriesId = playoffSeriesId; this.seriesGameNumber = seriesGameNumber;
    }

    public void complete(UUID matchId) {
        if (completedMatchId != null && !completedMatchId.equals(matchId)) {
            throw new IllegalStateException("Scheduled game already has another result");
        }
        completedMatchId = matchId;
    }

    public UUID getId() { return id; }
    public SaveGame getSave() { return save; }
    public LocalDate getGameDate() { return gameDate; }
    public String getHomeTeamCode() { return homeTeamCode; }
    public String getAwayTeamCode() { return awayTeamCode; }
    public MatchType getMatchType() { return matchType; }
    public int getSeasonEndYear() { return seasonEndYear; }
    public int getScheduleRound() { return scheduleRound; }
    public UUID getPlayoffSeriesId() { return playoffSeriesId; }
    public int getSeriesGameNumber() { return seriesGameNumber; }
    public UUID getCompletedMatchId() { return completedMatchId; }
    public boolean isCompleted() { return completedMatchId != null; }
}
