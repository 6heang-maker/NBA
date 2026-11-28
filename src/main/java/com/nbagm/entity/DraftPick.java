package com.nbagm.entity;

import com.nbagm.dto.Catalog;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class DraftPick {
    @Id
    private String id;
    private int draftYear;
    private int draftRound;
    private String originalTeam;
    private String ownerTeam;

    protected DraftPick() {}

    public DraftPick(Catalog.PickTransfer pick) {
        id = key(pick);
        draftYear = pick.year();
        draftRound = pick.round();
        originalTeam = pick.originalTeam();
        ownerTeam = pick.ownerTeam();
    }

    public static String key(Catalog.PickTransfer pick) {
        return pick.year() + "-" + pick.round() + "-" + pick.originalTeam();
    }

    public Catalog.PickTransfer data() {
        return new Catalog.PickTransfer(draftYear, draftRound, originalTeam, ownerTeam);
    }
}
