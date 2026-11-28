package com.nbagm.season;

import com.nbagm.entity.Ratings;
import java.util.Random;

public final class DevelopmentRules {
    private DevelopmentRules() {}

    public record Usage(long seconds, long points, long rebounds, long assists, long turnovers) {
        public static final Usage NONE = new Usage(0, 0, 0, 0, 0);

        double form(int overall) {
            if (seconds < 3600) return 0;
            double per36 = (points + .7 * rebounds + .9 * assists - .65 * turnovers) * 2160 / seconds;
            return Math.clamp((per36 - (20 + .4 * (overall - 60))) / 12, -1, 1);
        }
    }

    public static Ratings nextRatings(Ratings old, int age, Usage usage, Random random) {
        double ageEffect = age <= 22 ? 1.9 : age <= 25 ? 1.0 : age <= 29 ? .1 : age <= 32 ? -.9 : -2.1;
        double upside = Math.max(0, old.potential() - old.overall());
        double maturity = age <= 25 ? .11 : age <= 29 ? .05 : 0;
        double courtTime = Math.min(1, usage.seconds() / 60_000.0);
        double change = ageEffect + maturity * upside + .7 * courtTime * usage.form(old.overall())
                + (random.nextDouble() - .5) * 2;
        int inside = skill(old.inside(), change, random);
        int mid = skill(old.midrange(), change, random);
        int three = skill(old.threePoint(), change, random);
        int free = skill(old.freeThrow(), change, random);
        int pass = skill(old.passing(), change, random);
        int dribble = skill(old.dribbling(), change, random);
        int defense = skill(old.defense(), change, random);
        int rebound = skill(old.rebounding(), change, random);
        int speed = skill(old.speed(), change - (age >= 31 ? 1 : 0), random);
        int offenseIq = skill(old.offensiveIq(), change + (age >= 29 ? .6 : 0), random);
        int defenseIq = skill(old.defensiveIq(), change + (age >= 29 ? .6 : 0), random);
        int recomputed = (int) Math.round((2 * inside + mid + 2 * three + free + 2 * pass + dribble
                + 2 * defense + rebound + speed + offenseIq + defenseIq) / 15.0);
        int overall = Math.clamp(recomputed, Math.max(0, old.overall() - 6), Math.min(100, old.overall() + 6));
        int potentialChange = (int) Math.round(.6 * change) - (age >= 27 ? 1 : 0);
        int potential = Math.clamp(old.potential() + Math.clamp(potentialChange, -5, 5), 0, 100);
        return new Ratings(overall, potential, inside, mid, three, free, pass, dribble, defense, rebound, speed,
                offenseIq, defenseIq);
    }

    private static int skill(int previous, double change, Random random) {
        int delta = (int) Math.round(change + (random.nextDouble() - .5) * 2.4);
        return Math.clamp(previous + Math.clamp(delta, -5, 5), 0, 100);
    }

    public static double retirementChance(int age, Ratings ratings, Usage usage, boolean hasNextContract) {
        if (age < 30) return 0;
        double base = age <= 32 ? .006 * (age - 29) : .035 + .055 * (age - 33);
        double performance = .035 * usage.form(ratings.overall());
        double limitedMinutes = age >= 33 && usage.seconds() < 18_000 ? .06 : 0;
        double chance = base + (65 - ratings.overall()) * .002 + limitedMinutes - performance
                + (hasNextContract ? -.025 : .035);
        return Math.clamp(chance, 0, age <= 32 ? .035 : .75);
    }
}
