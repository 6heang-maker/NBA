package com.nbagm.entity;

import com.nbagm.dto.Catalog;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;

@Entity
public class Player {
    @Id
    private String id;
    private String name;
    private int age;
    private String position;
    private int heightInches;
    private int weightPounds;
    @Embedded
    private Ratings ratings;
    private long salary;
    private int contractEndYear;
    private String teamCode;
    private String entryType;
    private int entryYear;
    @Embedded
    private Catalog.HistoricalFacts historical;

    protected Player() {}

    public Player(Catalog.Player data) {
        id = data.id();
        name = data.name();
        age = data.age();
        position = data.position();
        heightInches = data.heightInches();
        weightPounds = data.weightPounds();
        ratings = data.ratings();
        salary = data.salary();
        contractEndYear = data.contractEndYear();
        teamCode = data.teamCode();
        entryType = data.entryType();
        entryYear = data.entryYear();
        historical = data.historical();
    }

    public Catalog.Player data() {
        return new Catalog.Player(id, name, age, position, heightInches, weightPounds,
                ratings, salary, contractEndYear, teamCode, entryType, entryYear, historical);
    }
}
