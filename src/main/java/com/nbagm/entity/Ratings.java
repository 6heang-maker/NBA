package com.nbagm.entity;

import jakarta.persistence.Embeddable;

@Embeddable
public record Ratings(int overall, int potential, int inside, int midrange,
                      int threePoint, int freeThrow, int passing, int dribbling,
                      int defense, int rebounding, int speed, int offensiveIq, int defensiveIq) {
    public boolean isValid() {
        return java.util.stream.IntStream.of(overall, potential, inside, midrange, threePoint,
                freeThrow, passing, dribbling, defense, rebounding, speed, offensiveIq, defensiveIq)
                .allMatch(value -> value >= 0 && value <= 100);
    }
}
