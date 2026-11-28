package com.nbagm.entity;

import com.nbagm.season.SeasonRules;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Column;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Entity
public class SaveGame {
    @Id
    private UUID id;
    private String ownerHash;
    private String teamCode;
    private Instant createdAt;
    private LocalDate gameDate;
    private int seasonEndYear;
    @jakarta.persistence.Enumerated(jakarta.persistence.EnumType.STRING)
    @Column(columnDefinition = "enum('COMPLETE','PLAYOFFS','REGULAR_SEASON')")
    private SeasonPhase seasonPhase;
    private Boolean offseasonActive;

    protected SaveGame() {}

    public SaveGame(String ownerHash, String teamCode) {
        id = UUID.randomUUID();
        this.ownerHash = ownerHash;
        this.teamCode = teamCode;
        createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        gameDate = LocalDate.of(2018, 10, 16);
        seasonEndYear = SeasonRules.FIRST_YEAR;
        seasonPhase = SeasonPhase.REGULAR_SEASON;
    }

    public UUID getId() { return id; }
    public String getTeamCode() { return teamCode; }
    public Instant getCreatedAt() { return createdAt; }
    public LocalDate getGameDate() { return gameDate; }
    public int getSeasonEndYear() { return seasonEndYear; }
    public SeasonPhase getSeasonPhase() {
        if (Boolean.TRUE.equals(offseasonActive)) return SeasonPhase.OFFSEASON;
        return seasonPhase == null ? SeasonPhase.REGULAR_SEASON : seasonPhase;
    }
    public int rosterSeasonEndYear() { return getSeasonPhase() == SeasonPhase.OFFSEASON ? seasonEndYear + 1 : seasonEndYear; }
    public boolean isFinished() { return seasonEndYear == SeasonRules.LAST_YEAR && getSeasonPhase() == SeasonPhase.COMPLETE; }
    public void advanceTo(LocalDate date) { if (date.isAfter(gameDate)) gameDate = date; }
    public void setSeasonPhase(SeasonPhase phase) {
        offseasonActive = phase == SeasonPhase.OFFSEASON;
        seasonPhase = offseasonActive ? SeasonPhase.COMPLETE : phase;
    }
    public void startSeason(int year, LocalDate openingDay) {
        seasonEndYear = year;
        gameDate = openingDay;
        setSeasonPhase(SeasonPhase.REGULAR_SEASON);
    }
}
