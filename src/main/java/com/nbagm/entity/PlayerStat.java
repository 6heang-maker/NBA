package com.nbagm.entity;

import com.nbagm.engine.BasketballGameEngine;
import jakarta.persistence.*;

@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"match_id", "game_player_id"}))
public class PlayerStat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "match_id")
    private GameMatch match;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "game_player_id")
    private GamePlayer gamePlayer;
    private String teamCode;
    private boolean starter;
    private int secondsPlayed;
    private int points;
    private int rebounds;
    private int assists;
    private int steals;
    private int blocks;
    private int turnovers;
    private int fouls;
    private int fieldGoalsMade;
    private int fieldGoalsAttempted;
    private int threePointersMade;
    private int threePointersAttempted;
    private int freeThrowsMade;
    private int freeThrowsAttempted;

    protected PlayerStat() {}

    public PlayerStat(GameMatch match, GamePlayer gamePlayer, String teamCode,
                      BasketballGameEngine.PlayerResult result) {
        this.match = match;
        this.gamePlayer = gamePlayer;
        this.teamCode = teamCode;
        starter = result.starter();
        secondsPlayed = result.secondsPlayed();
        points = result.points(); rebounds = result.rebounds(); assists = result.assists();
        steals = result.steals(); blocks = result.blocks(); turnovers = result.turnovers();
        fouls = result.fouls(); fieldGoalsMade = result.fieldGoalsMade();
        fieldGoalsAttempted = result.fieldGoalsAttempted();
        threePointersMade = result.threePointersMade();
        threePointersAttempted = result.threePointersAttempted();
        freeThrowsMade = result.freeThrowsMade();
        freeThrowsAttempted = result.freeThrowsAttempted();
    }

    public GamePlayer getGamePlayer() { return gamePlayer; }
    public String getTeamCode() { return teamCode; }
    public boolean isStarter() { return starter; }
    public int getSecondsPlayed() { return secondsPlayed; }
    public int getPoints() { return points; }
    public int getRebounds() { return rebounds; }
    public int getAssists() { return assists; }
    public int getSteals() { return steals; }
    public int getBlocks() { return blocks; }
    public int getTurnovers() { return turnovers; }
    public int getFouls() { return fouls; }
    public int getFieldGoalsMade() { return fieldGoalsMade; }
    public int getFieldGoalsAttempted() { return fieldGoalsAttempted; }
    public int getThreePointersMade() { return threePointersMade; }
    public int getThreePointersAttempted() { return threePointersAttempted; }
    public int getFreeThrowsMade() { return freeThrowsMade; }
    public int getFreeThrowsAttempted() { return freeThrowsAttempted; }
}
