package com.nbagm.entity;

import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "team_code"}))
public class SeasonTeam {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @Column(name = "team_code", nullable = false)
    private String teamCode;
    private String conference;
    private int lotteryOrder;
    private Integer playoffSeed;

    protected SeasonTeam() {}
    public SeasonTeam(SaveGame save, Team team, int lotteryOrder) {
        this.save = save; teamCode = team.getCode(); conference = team.getConference();
        this.lotteryOrder = lotteryOrder;
    }
    public void setPlayoffSeed(Integer seed) { playoffSeed = seed; }
    public String getTeamCode() { return teamCode; }
    public String getConference() { return conference; }
    public int getLotteryOrder() { return lotteryOrder; }
    public Integer getPlayoffSeed() { return playoffSeed; }
}
