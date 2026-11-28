package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "completed_year"}))
public class Offseason {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @Column(name = "completed_year", nullable = false)
    private int completedYear;
    private String championTeam;
    private LocalDate finalsEndedOn;
    private LocalDate startedOn;
    private LocalDate draftDay;
    private LocalDate lotteryOn;
    private LocalDate draftEndedOn;
    private LocalDate nextSeasonOpenedOn;

    protected Offseason() {}

    public Offseason(SaveGame save, String championTeam, LocalDate finalsEndedOn, LocalDate draftDay) {
        this.save = save;
        this.completedYear = save.getSeasonEndYear();
        this.championTeam = championTeam;
        this.finalsEndedOn = finalsEndedOn;
        this.startedOn = save.getGameDate();
        this.draftDay = draftDay.isAfter(startedOn) ? draftDay : startedOn;
    }

    public Long getId() { return id; }
    public int getCompletedYear() { return completedYear; }
    public String getChampionTeam() { return championTeam; }
    public LocalDate getFinalsEndedOn() { return finalsEndedOn; }
    public LocalDate getStartedOn() { return startedOn; }
    public LocalDate getDraftDay() { return draftDay; }
    public LocalDate getLotteryOn() { return lotteryOn; }
    public LocalDate getDraftEndedOn() { return draftEndedOn; }
    public LocalDate getNextSeasonOpenedOn() { return nextSeasonOpenedOn; }
    public void holdLottery(LocalDate date) { lotteryOn = date; }
    public void completeDraft(LocalDate date) { draftEndedOn = date; }
    public void openNextSeason(LocalDate date) { nextSeasonOpenedOn = date; }
}
