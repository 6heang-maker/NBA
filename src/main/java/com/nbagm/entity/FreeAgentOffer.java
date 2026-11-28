package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"contest_id", "team_code"}))
public class FreeAgentOffer {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "contest_id")
    private FreeAgentContest contest;
    @Column(name = "team_code", nullable = false)
    private String teamCode;
    private long annualSalary;
    private int contractYears;
    private LocalDate proposedOn;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String decisionReason;
    private Integer startSeasonEndYear;

    protected FreeAgentOffer() {}

    public FreeAgentOffer(FreeAgentContest contest, String teamCode, long annualSalary, int contractYears, LocalDate date,
                          int startSeasonEndYear) {
        this.contest = contest;
        this.teamCode = teamCode;
        this.startSeasonEndYear = startSeasonEndYear;
        propose(annualSalary, contractYears, date);
    }

    public void propose(long annualSalary, int contractYears, LocalDate date) {
        this.annualSalary = annualSalary;
        this.contractYears = contractYears;
        proposedOn = date;
        finish(Status.ACTIVE, null);
    }

    public void finish(Status status, String reason) {
        this.status = status;
        decisionReason = reason;
    }

    public Long getId() { return id; }
    public FreeAgentContest getContest() { return contest; }
    public String getTeamCode() { return teamCode; }
    public long getAnnualSalary() { return annualSalary; }
    public int getContractYears() { return contractYears; }
    public LocalDate getProposedOn() { return proposedOn; }
    public Status getStatus() { return status; }
    public String getDecisionReason() { return decisionReason; }
    public boolean isActive() { return status == Status.ACTIVE; }
    public int startYear() { return startSeasonEndYear == null ? 2019 : startSeasonEndYear; }
    public long salaryInSeason(int year) {
        return year >= startYear() && year < startYear() + contractYears ? annualSalary : 0;
    }

    public enum Status { ACTIVE, CANCELLED, WON, LOST, REJECTED }
}
