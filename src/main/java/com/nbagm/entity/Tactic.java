package com.nbagm.entity;

import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "team_code"}))
public class Tactic {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @Column(name = "team_code", nullable = false)
    private String teamCode;
    @Enumerated(EnumType.STRING)
    private OffenseStyle offenseStyle;
    @Enumerated(EnumType.STRING)
    private DefenseStyle defenseStyle;
    @Enumerated(EnumType.STRING)
    private PaceStyle paceStyle;
    private Long featuredPlayerId;

    protected Tactic() {}

    public Tactic(SaveGame save, String teamCode, OffenseStyle offenseStyle,
                  DefenseStyle defenseStyle, PaceStyle paceStyle, Long featuredPlayerId) {
        this.save = save;
        this.teamCode = teamCode;
        update(offenseStyle, defenseStyle, paceStyle, featuredPlayerId);
    }

    public void update(OffenseStyle offenseStyle, DefenseStyle defenseStyle,
                       PaceStyle paceStyle, Long featuredPlayerId) {
        this.offenseStyle = offenseStyle;
        this.defenseStyle = defenseStyle;
        this.paceStyle = paceStyle;
        this.featuredPlayerId = featuredPlayerId;
    }

    public String getTeamCode() { return teamCode; }
    public OffenseStyle getOffenseStyle() { return offenseStyle; }
    public DefenseStyle getDefenseStyle() { return defenseStyle; }
    public PaceStyle getPaceStyle() { return paceStyle; }
    public Long getFeaturedPlayerId() { return featuredPlayerId; }
}
