package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "player_id", "opened_on"}))
public class FreeAgentContest {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private GamePlayer player;
    @Column(name = "opened_on", nullable = false)
    private LocalDate openedOn;
    private LocalDate closesOn;
    private LocalDate resolvedOn;
    private String winnerTeam;

    protected FreeAgentContest() {}

    public FreeAgentContest(SaveGame save, GamePlayer player, LocalDate openedOn, LocalDate closesOn) {
        this.save = save;
        this.player = player;
        this.openedOn = openedOn;
        this.closesOn = closesOn;
    }

    public Long getId() { return id; }
    public GamePlayer getPlayer() { return player; }
    public LocalDate getOpenedOn() { return openedOn; }
    public LocalDate getClosesOn() { return closesOn; }
    public LocalDate getResolvedOn() { return resolvedOn; }
    public String getWinnerTeam() { return winnerTeam; }

    public void resolve(LocalDate date, String winnerTeam) {
        resolvedOn = date;
        this.winnerTeam = winnerTeam;
    }
}
