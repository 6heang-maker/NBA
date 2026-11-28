package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = {
        @UniqueConstraint(columnNames = {"offseason_id", "pick_number"}),
        @UniqueConstraint(columnNames = {"player_id"})
})
public class RookieRight {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "offseason_id")
    private Offseason offseason;
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private GamePlayer player;
    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "pick_id", unique = true)
    private GamePick pick;
    @Column(name = "pick_number", nullable = false)
    private int pickNumber;
    private String teamCode;
    private long annualSalary;
    private int contractYears;
    private boolean automatic;
    @Enumerated(EnumType.STRING)
    private Status status;
    private LocalDate resolvedOn;

    protected RookieRight() {}

    public RookieRight(Offseason offseason, GamePlayer player, GamePick pick, long annualSalary, int years,
                       boolean automatic) {
        this.offseason = offseason;
        this.player = player;
        this.pick = pick;
        pickNumber = pick.getPickNumber();
        teamCode = pick.getOwnerTeam();
        this.annualSalary = annualSalary;
        contractYears = years;
        this.automatic = automatic;
        status = Status.UNSIGNED;
    }

    public void resolve(Status outcome, LocalDate date) {
        status = outcome;
        resolvedOn = date;
    }

    public Long getId() { return id; }
    public GamePlayer getPlayer() { return player; }
    public GamePick getPick() { return pick; }
    public int getPickNumber() { return pickNumber; }
    public String getTeamCode() { return teamCode; }
    public long getAnnualSalary() { return annualSalary; }
    public int getContractYears() { return contractYears; }
    public boolean isAutomatic() { return automatic; }
    public Status getStatus() { return status; }
    public LocalDate getResolvedOn() { return resolvedOn; }
    public enum Status { UNSIGNED, SIGNED, RENOUNCED }
}
