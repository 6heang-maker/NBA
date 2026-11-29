package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;

@Entity
public class ContractActivity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    private LocalDate gameDate;
    @Enumerated(EnumType.STRING)
    private Kind activityKind;
    private String teamCode;
    private Long playerId;
    private String playerName;
    private long annualSalary;
    private int contractEndYear;

    protected ContractActivity() {}

    public ContractActivity(SaveGame save, Kind kind, GamePlayer player, String teamCode,
                            long annualSalary, int contractEndYear) {
        this.save = save;
        gameDate = save.getGameDate();
        activityKind = kind;
        this.teamCode = teamCode;
        playerId = player.getId();
        playerName = player.getName();
        this.annualSalary = annualSalary;
        this.contractEndYear = contractEndYear;
    }

    public View view() {
        return new View(id, gameDate, activityKind, teamCode, playerId, playerName, annualSalary, contractEndYear,
                playerName != null && playerName.startsWith("가상 대체 선수 "));
    }

    public enum Kind { SIGNING, RELEASE, RENEWAL }
    public record View(Long id, LocalDate gameDate, Kind kind, String teamCode, Long playerId,
                       String playerName, long annualSalary, int contractEndYear, boolean replacement) {}
}
