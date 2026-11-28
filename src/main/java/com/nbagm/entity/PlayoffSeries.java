package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.UUID;

@Entity
public class PlayoffSeries {
    @Id
    private UUID id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @Enumerated(EnumType.STRING)
    private PlayoffRound playoffRound;
    private String conference;
    private int bracketOrder;
    private String higherSeedTeam;
    private String lowerSeedTeam;
    private int higherSeed;
    private int lowerSeed;
    private int winsRequired;
    private int higherSeedWins;
    private int lowerSeedWins;
    private String winnerTeam;
    private LocalDate startDate;
    private Integer seasonEndYear;

    protected PlayoffSeries() {}
    public PlayoffSeries(SaveGame save, PlayoffRound round, String conference, int bracketOrder,
                         String higherTeam, int higherSeed, String lowerTeam, int lowerSeed,
                         LocalDate startDate) {
        id = UUID.randomUUID(); this.save = save; playoffRound = round;
        seasonEndYear = save.getSeasonEndYear();
        this.conference = conference; this.bracketOrder = bracketOrder;
        higherSeedTeam = higherTeam; lowerSeedTeam = lowerTeam;
        this.higherSeed = higherSeed; this.lowerSeed = lowerSeed; this.startDate = startDate;
        winsRequired = switch (round) {
            case FIRST_ROUND, SECOND_ROUND -> 2;
            case CONFERENCE_FINAL -> 3;
            case NBA_FINAL -> 4;
        };
    }
    public void recordWinner(String teamCode) {
        if (isComplete()) return;
        if (teamCode.equals(higherSeedTeam)) higherSeedWins++;
        else if (teamCode.equals(lowerSeedTeam)) lowerSeedWins++;
        else throw new IllegalArgumentException("Winner is not in this series");
        if (higherSeedWins == winsRequired) winnerTeam = higherSeedTeam;
        if (lowerSeedWins == winsRequired) winnerTeam = lowerSeedTeam;
    }
    public boolean isComplete() { return winnerTeam != null; }
    public int gamesPlayed() { return higherSeedWins + lowerSeedWins; }
    public UUID getId() { return id; }
    public PlayoffRound getPlayoffRound() { return playoffRound; }
    public String getConference() { return conference; }
    public int getBracketOrder() { return bracketOrder; }
    public String getHigherSeedTeam() { return higherSeedTeam; }
    public String getLowerSeedTeam() { return lowerSeedTeam; }
    public int getHigherSeed() { return higherSeed; }
    public int getLowerSeed() { return lowerSeed; }
    public int getWinsRequired() { return winsRequired; }
    public int getHigherSeedWins() { return higherSeedWins; }
    public int getLowerSeedWins() { return lowerSeedWins; }
    public String getWinnerTeam() { return winnerTeam; }
    public LocalDate getStartDate() { return startDate; }
    public int seasonEndYear() { return seasonEndYear == null ? 2019 : seasonEndYear; }
}
