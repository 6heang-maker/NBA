package com.nbagm.entity;

import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"offseason_id", "player_id"}))
public class PlayerDevelopment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "offseason_id")
    private Offseason offseason;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "player_id")
    private GamePlayer player;
    private String previousTeam;
    private int oldAge;
    private int age;
    @Column(length = 700)
    private String oldRatings;
    @Column(length = 700)
    private String newRatings;
    private long regularSeconds;
    private long regularPoints;
    private double retirementChance;
    private boolean retired;
    private boolean contractExpired;
    private boolean extensionApplied;
    private long oldSalary;
    private int oldContractEndYear;
    private long newSalary;
    private int newContractEndYear;

    protected PlayerDevelopment() {}

    public PlayerDevelopment(Offseason offseason, GamePlayer player, String previousTeam, int oldAge,
                             String oldRatings, String newRatings, long regularSeconds, long regularPoints,
                             double retirementChance, boolean contractExpired, boolean extensionApplied,
                             long oldSalary, int oldContractEndYear) {
        this.offseason = offseason;
        this.player = player;
        this.previousTeam = previousTeam;
        this.oldAge = oldAge;
        this.age = player.getAge();
        this.oldRatings = oldRatings;
        this.newRatings = newRatings;
        this.regularSeconds = regularSeconds;
        this.regularPoints = regularPoints;
        this.retirementChance = retirementChance;
        retired = player.isRetired();
        this.contractExpired = contractExpired;
        this.extensionApplied = extensionApplied;
        this.oldSalary = oldSalary;
        this.oldContractEndYear = oldContractEndYear;
        newSalary = player.getSalary();
        newContractEndYear = player.getContractEndYear();
    }

    public GamePlayer getPlayer() { return player; }
    public String getPreviousTeam() { return previousTeam; }
    public int getOldAge() { return oldAge; }
    public int getAge() { return age; }
    public String getOldRatings() { return oldRatings; }
    public String getNewRatings() { return newRatings; }
    public long getRegularSeconds() { return regularSeconds; }
    public long getRegularPoints() { return regularPoints; }
    public double getRetirementChance() { return retirementChance; }
    public boolean isRetired() { return retired; }
    public boolean isContractExpired() { return contractExpired; }
    public boolean isExtensionApplied() { return extensionApplied; }
    public long getOldSalary() { return oldSalary; }
    public int getOldContractEndYear() { return oldContractEndYear; }
    public long getNewSalary() { return newSalary; }
    public int getNewContractEndYear() { return newContractEndYear; }
}
