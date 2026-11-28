package com.nbagm.dto;

import com.nbagm.entity.Ratings;
import jakarta.persistence.Embeddable;
import java.time.LocalDate;
import java.util.List;

public record Catalog(String source, String reuseBasis, String ratingsBasis, String entryYearBasis,
                      LocalDate openingDate,
                      List<Player> players, List<PickTransfer> pickTransfers, String dataKind) {
    public record Player(String id, String name, int age, String position, int heightInches,
                         int weightPounds, Ratings ratings, long salary, int contractEndYear,
                         String teamCode, String entryType, int entryYear, HistoricalFacts historical) {
        public Player(String id, String name, int age, String position, int heightInches, int weightPounds,
                      Ratings ratings, long salary, int contractEndYear, String teamCode, String entryType, int entryYear) {
            this(id, name, age, position, heightInches, weightPounds, ratings, salary, contractEndYear,
                    teamCode, entryType, entryYear, null);
        }
    }

    @Embeddable
    public record HistoricalFacts(LocalDate birthDate, Integer birthYear, Integer nbaDebutSeasonEndYear,
                                  Integer historicalDraftYear, Integer historicalDraftRound, Integer historicalDraftPick,
                                  String openingTwoWayTeam, Integer strengthRating, String ageBasis, String ratingsSource,
                                  String rosterBasis, String measurementsBasis, String salaryBasis, String contractEndBasis,
                                  String draftBasis) {}

    public record PickTransfer(int year, int round, String originalTeam, String ownerTeam) {}
}
