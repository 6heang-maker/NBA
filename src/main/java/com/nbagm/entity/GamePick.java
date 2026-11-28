package com.nbagm.entity;

import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"save_id", "source_pick_id"}))
public class GamePick {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "source_pick_id")
    private DraftPick source;
    private String ownerTeam;
    private Integer pickNumber;
    private boolean used;

    protected GamePick() {}

    public GamePick(SaveGame save, DraftPick source) {
        this.save = save;
        this.source = source;
        ownerTeam = source.data().ownerTeam();
    }

    public Long getId() { return id; }
    public String getOwnerTeam() { return ownerTeam; }
    public String getOriginalTeam() { return source.data().originalTeam(); }
    public int getDraftYear() { return source.data().year(); }
    public int getDraftRound() { return source.data().round(); }
    public Integer getPickNumber() { return pickNumber; }
    public boolean isUsed() { return used; }
    public void transferTo(String newTeam) { ownerTeam = newTeam; }
    public void assignNumber(int number) {
        if (pickNumber != null || number < 1 || number > 60) throw new IllegalStateException("Invalid pick order");
        pickNumber = number;
    }

    public void use() {
        if (used || pickNumber == null) throw new IllegalStateException("Pick is not available");
        used = true;
    }
}
