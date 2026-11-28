package com.nbagm.entity;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Entity
public class TradeRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "save_id")
    private SaveGame save;
    private int seasonEndYear;
    private LocalDate gameDate;
    private String firstTeam;
    private String secondTeam;
    private boolean automatic;
    private Boolean offseason;
    private double firstSentValue;
    private double firstReceivedValue;
    private double secondSentValue;
    private double secondReceivedValue;
    @ElementCollection
    @CollectionTable(name = "trade_record_asset", joinColumns = @JoinColumn(name = "trade_id"))
    @OrderColumn(name = "asset_order")
    private List<Asset> assets = new ArrayList<>();

    protected TradeRecord() {}

    public TradeRecord(SaveGame save, String firstTeam, String secondTeam, boolean automatic,
                       double firstSentValue, double firstReceivedValue, double secondSentValue,
                       double secondReceivedValue, List<Asset> assets) {
        this.save = save;
        seasonEndYear = save.getSeasonEndYear();
        gameDate = save.getGameDate();
        this.firstTeam = firstTeam;
        this.secondTeam = secondTeam;
        this.automatic = automatic;
        offseason = save.getSeasonPhase() == SeasonPhase.OFFSEASON;
        this.firstSentValue = firstSentValue;
        this.firstReceivedValue = firstReceivedValue;
        this.secondSentValue = secondSentValue;
        this.secondReceivedValue = secondReceivedValue;
        this.assets.addAll(assets);
    }

    public Long getId() { return id; }
    public LocalDate getGameDate() { return gameDate; }
    public String getFirstTeam() { return firstTeam; }
    public String getSecondTeam() { return secondTeam; }
    public boolean isAutomatic() { return automatic; }
    public boolean isOffseason() { return Boolean.TRUE.equals(offseason); }
    public double getFirstSentValue() { return firstSentValue; }
    public double getFirstReceivedValue() { return firstReceivedValue; }
    public double getSecondSentValue() { return secondSentValue; }
    public double getSecondReceivedValue() { return secondReceivedValue; }
    public List<Asset> getAssets() { return List.copyOf(assets); }

    @Embeddable
    public record Asset(long assetId, @Enumerated(EnumType.STRING) AssetKind assetKind, String fromTeam,
                        String toTeam, String playerName, Long annualSalary, Integer contractEndYear,
                        Integer draftYear, Integer draftRound, String originalTeam) {
        public static Asset player(GamePlayer player, String fromTeam, String toTeam) {
            return new Asset(player.getId(), AssetKind.PLAYER, fromTeam, toTeam, player.getName(),
                    player.getSalary(), player.getContractEndYear(), null, null, null);
        }

        public static Asset pick(GamePick pick, String fromTeam, String toTeam) {
            return new Asset(pick.getId(), AssetKind.PICK, fromTeam, toTeam, null, null, null,
                    pick.getDraftYear(), pick.getDraftRound(), pick.getOriginalTeam());
        }
    }

    public enum AssetKind { PLAYER, PICK }
}
