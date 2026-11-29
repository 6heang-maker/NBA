package com.nbagm.engine;

import com.nbagm.entity.*;
import java.util.*;
import java.util.function.ToDoubleFunction;

/** Pure, deterministic-by-seed possession engine. It has no database or HTTP dependency. */
public class BasketballGameEngine {
    public static final int MAX_MINUTES = 40;
    public record PlayerInput(long id, String name, String position, Ratings ratings,
                              boolean starter, int rotationMinutes) {}
    public record TacticInput(OffenseStyle offense, DefenseStyle defense, PaceStyle pace,
                              Long featuredPlayerId) {}
    public record TeamInput(String code, List<PlayerInput> players, TacticInput tactic) {}
    public record PlayerResult(long playerId, boolean starter, int secondsPlayed, int points,
                               int rebounds, int assists, int steals, int blocks, int turnovers,
                               int fouls, int fieldGoalsMade, int fieldGoalsAttempted,
                               int threePointersMade, int threePointersAttempted,
                               int freeThrowsMade, int freeThrowsAttempted) {}
    public record Result(String homeTeamCode, String awayTeamCode, int homeScore, int awayScore,
                         List<Integer> homePeriodScores, List<Integer> awayPeriodScores,
                         int overtimeCount, Map<Long, PlayerResult> playerResults) {}

    private final Random random;
    private final Map<Long, MutableStat> stats = new LinkedHashMap<>();

    public BasketballGameEngine(long seed) {
        random = new Random(seed);
    }

    public Result simulate(TeamInput home, TeamInput away) {
        validate(home);
        validate(away);
        home.players().forEach(player -> stats.put(player.id(), new MutableStat(player)));
        away.players().forEach(player -> stats.put(player.id(), new MutableStat(player)));
        List<Integer> homePeriods = new ArrayList<>();
        List<Integer> awayPeriods = new ArrayList<>();

        for (int period = 0; period < 4; period++) {
            int possessions = Math.max(18, (int) Math.round((pace(home) + pace(away)) / 8.0
                    + random.nextGaussian() * 1.8));
            playPeriod(home, away, possessions, homePeriods, awayPeriods);
        }

        int overtimeCount = 0;
        while (sum(homePeriods) == sum(awayPeriods)) {
            overtimeCount++;
            int possessions = Math.max(8, 10 + (int) Math.round(random.nextGaussian()));
            playPeriod(overtimeRotation(home), overtimeRotation(away), possessions, homePeriods, awayPeriods);
        }

        Map<Long, PlayerResult> results = new LinkedHashMap<>();
        stats.forEach((id, stat) -> results.put(id, stat.result()));
        return new Result(home.code(), away.code(), sum(homePeriods), sum(awayPeriods),
                List.copyOf(homePeriods), List.copyOf(awayPeriods), overtimeCount,
                Collections.unmodifiableMap(results));
    }

    private void playPeriod(TeamInput home, TeamInput away, int possessions,
                            List<Integer> homePeriods, List<Integer> awayPeriods) {
        int homeBefore = teamPoints(home);
        int awayBefore = teamPoints(away);
        boolean homeFirst = random.nextBoolean();
        for (int i = 0; i < possessions; i++) {
            if (homeFirst) {
                possession(home, away, true);
                possession(away, home, false);
            } else {
                possession(away, home, false);
                possession(home, away, true);
            }
        }
        homePeriods.add(teamPoints(home) - homeBefore);
        awayPeriods.add(teamPoints(away) - awayBefore);
    }

    private void possession(TeamInput offense, TeamInput defense, boolean homeCourt) {
        PlayerInput shooter = chooseShooter(offense);
        PlayerInput primaryDefender = choose(defense.players(),
                player -> playingWeight(player) * (player.ratings().defense() + player.ratings().speed()));
        double ballSecurity = (shooter.ratings().dribbling() + teamAverage(offense,
                player -> player.ratings().passing())) / 2.0;
        double pressure = teamAverage(defense, player -> player.ratings().defense());
        double turnoverChance = .135 + (pressure - ballSecurity) * .00125;
        if (defense.tactic().defense() == DefenseStyle.PRESS) turnoverChance += .025;
        if (offense.tactic().pace() == PaceStyle.FAST) turnoverChance += .008;
        turnoverChance = clamp(turnoverChance, .075, .235);
        if (random.nextDouble() < turnoverChance) {
            stats.get(shooter.id()).turnovers++;
            if (random.nextDouble() < .56) {
                PlayerInput thief = choose(defense.players(), player -> playingWeight(player)
                        * (player.ratings().defense() + player.ratings().speed()));
                stats.get(thief.id()).steals++;
            }
            return;
        }
        takeShot(offense, defense, shooter, primaryDefender, homeCourt, 0);
    }

    private void takeShot(TeamInput offense, TeamInput defense, PlayerInput shooter,
                          PlayerInput defender, boolean homeCourt, int secondChance) {
        boolean three = random.nextDouble() < threePointShare(offense, defense, shooter);
        double foulChance = three ? .035 : .105;
        if (offense.tactic().offense() == OffenseStyle.INSIDE && !three) foulChance += .025;
        if (defense.tactic().defense() == DefenseStyle.PRESS) foulChance += .012;
        if (defense.tactic().defense() == DefenseStyle.PAINT && !three) foulChance += .010;

        if (random.nextDouble() < foulChance) {
            MutableStat defenderStat = stats.get(defender.id());
            defenderStat.fouls++;
            int attempts = three ? 3 : 2;
            MutableStat shooterStat = stats.get(shooter.id());
            for (int i = 0; i < attempts; i++) {
                shooterStat.freeThrowsAttempted++;
                double probability = clamp(.705 + (shooter.ratings().freeThrow() - 50) * .0042,
                        .48, .93);
                if (random.nextDouble() < probability) {
                    shooterStat.freeThrowsMade++;
                    shooterStat.points++;
                }
            }
            return;
        }

        MutableStat shooterStat = stats.get(shooter.id());
        shooterStat.fieldGoalsAttempted++;
        if (three) shooterStat.threePointersAttempted++;
        double defenseRating = defender.ratings().defense() * .55
                + teamAverage(defense, player -> player.ratings().defensiveIq()) * .45;
        double probability;
        if (three) {
            probability = .355 + (shooter.ratings().threePoint() - 65) * .0025
                    + (shooter.ratings().offensiveIq() - defenseRating) * .0014;
            if (defense.tactic().defense() == DefenseStyle.PAINT) probability += .014;
        } else {
            double insideShare = switch (offense.tactic().offense()) {
                case INSIDE -> .78;
                case THREE_POINT -> .38;
                default -> shooter.position().equals("C") || shooter.position().equals("PF") ? .68 : .50;
            };
            double shotSkill = shooter.ratings().inside() * insideShare
                    + shooter.ratings().midrange() * (1 - insideShare);
            probability = .514 + (shotSkill - 65) * .0035
                    + (shooter.ratings().offensiveIq() - defenseRating) * .0015;
            if (defense.tactic().defense() == DefenseStyle.PAINT) probability -= .030;
        }
        if (homeCourt) probability += .006;
        if (secondChance > 0) probability -= .012;
        probability = clamp(probability, three ? .200 : .365, three ? .440 : .665);

        if (random.nextDouble() < probability) {
            shooterStat.fieldGoalsMade++;
            if (three) shooterStat.threePointersMade++;
            shooterStat.points += three ? 3 : 2;
            maybeAssist(offense, shooter);
            return;
        }

        if (!three && random.nextDouble() < clamp(.15 + (defender.ratings().defense() - 60) * .0025,
                .06, .25)) {
            PlayerInput blocker = choose(defense.players(), BasketballGameEngine::blockWeight);
            stats.get(blocker.id()).blocks++;
        }
        double offenseRebounding = teamAverage(offense, player -> player.ratings().rebounding());
        double defenseRebounding = teamAverage(defense, player -> player.ratings().rebounding());
        double offensiveReboundChance = clamp(.245 + (offenseRebounding - defenseRebounding) * .002,
                .16, .34);
        if (random.nextDouble() < offensiveReboundChance) {
            PlayerInput rebounder = choose(offense.players(), player -> playingWeight(player)
                    * Math.pow(player.ratings().rebounding(), 2));
            stats.get(rebounder.id()).rebounds++;
            if (secondChance < 2) {
                PlayerInput nextShooter = random.nextDouble() < .45 ? rebounder : chooseShooter(offense);
                PlayerInput nextDefender = choose(defense.players(), player -> playingWeight(player)
                        * player.ratings().defense());
                takeShot(offense, defense, nextShooter, nextDefender, homeCourt, secondChance + 1);
            }
        } else {
            PlayerInput rebounder = choose(defense.players(), player -> playingWeight(player)
                    * Math.pow(player.ratings().rebounding(), 2));
            stats.get(rebounder.id()).rebounds++;
        }
    }

    private void maybeAssist(TeamInput offense, PlayerInput shooter) {
        double passing = teamAverage(offense, player -> player.ratings().passing());
        double chance = clamp(.62 + (passing - 60) * .003, .45, .76);
        if (random.nextDouble() >= chance) return;
        List<PlayerInput> passers = offense.players().stream().filter(player -> player.id() != shooter.id()).toList();
        if (!passers.isEmpty()) {
            PlayerInput passer = choose(passers, BasketballGameEngine::assistWeight);
            stats.get(passer.id()).assists++;
        }
    }

    private static double assistWeight(PlayerInput player) {
        double role = switch (player.position()) {
            case "PG" -> 1.45;
            case "G", "SG" -> 1.2;
            default -> 1;
        };
        return playingWeight(player) * role * Math.pow(Math.max(1, player.ratings().passing() - 42), 2);
    }

    private static double blockWeight(PlayerInput player) {
        double role = switch (player.position()) {
            case "C" -> 2.8;
            case "F", "PF" -> 1.5;
            default -> 1;
        };
        double rimDefense = (player.ratings().defense() + player.ratings().rebounding()) / 2.0;
        return playingWeight(player) * role * Math.pow(Math.max(1, rimDefense - 35), 2);
    }

    private PlayerInput chooseShooter(TeamInput team) {
        return choose(team.players(), player -> {
            Ratings r = player.ratings();
            double skill = r.inside() + r.midrange() + r.threePoint() + r.offensiveIq();
            double featured = team.tactic().offense() == OffenseStyle.FEATURED
                    && Objects.equals(team.tactic().featuredPlayerId(), player.id()) ? 2.15 : 1.0;
            return playingWeight(player) * Math.pow(skill, 1.6) * featured;
        });
    }

    private double threePointShare(TeamInput offense, TeamInput defense, PlayerInput shooter) {
        double share = .34 + (shooter.ratings().threePoint() - shooter.ratings().inside()) * .003;
        if (shooter.position().equals("PG") || shooter.position().equals("SG")) share += .08;
        if (shooter.position().equals("C")) share -= .12;
        share += switch (offense.tactic().offense()) {
            case THREE_POINT -> .20;
            case INSIDE -> -.16;
            default -> 0;
        };
        if (defense.tactic().defense() == DefenseStyle.PAINT) share += .08;
        return clamp(share, .10, .72);
    }

    private TeamInput overtimeRotation(TeamInput team) {
        List<PlayerInput> byPriority = team.players().stream()
                .sorted(Comparator.comparing(PlayerInput::starter).reversed()
                        .thenComparing(PlayerInput::rotationMinutes, Comparator.reverseOrder())
                        .thenComparing(player -> player.ratings().overall(), Comparator.reverseOrder()))
                .toList();
        int remaining = 25;
        var rotation = new ArrayList<PlayerInput>();
        for (PlayerInput player : byPriority) {
            MutableStat stat = stats.get(player.id());
            int room = player.starter() ? MAX_MINUTES - stat.secondsPlayed / 60 : 5;
            int assigned = Math.min(remaining, Math.min(5, room));
            if (assigned == 0) continue;
            stat.secondsPlayed += assigned * 60;
            rotation.add(new PlayerInput(player.id(), player.name(), player.position(), player.ratings(),
                    player.starter(), assigned));
            remaining -= assigned;
            if (remaining == 0) break;
        }
        return new TeamInput(team.code(), rotation, team.tactic());
    }

    private int teamPoints(TeamInput team) {
        return team.players().stream().mapToInt(player -> stats.get(player.id()).points).sum();
    }

    private static int pace(TeamInput team) {
        return switch (team.tactic().pace()) {
            case FAST -> 104;
            case NORMAL -> 98;
            case SLOW -> 91;
        };
    }

    private static double playingWeight(PlayerInput player) {
        return Math.max(0, player.rotationMinutes());
    }

    private static double teamAverage(TeamInput team, ToDoubleFunction<PlayerInput> getter) {
        double denominator = team.players().stream().mapToDouble(BasketballGameEngine::playingWeight).sum();
        return team.players().stream().mapToDouble(player -> getter.applyAsDouble(player) * playingWeight(player)).sum()
                / denominator;
    }

    private PlayerInput choose(List<PlayerInput> players, ToDoubleFunction<PlayerInput> weight) {
        double total = players.stream().mapToDouble(player -> Math.max(0, weight.applyAsDouble(player))).sum();
        if (total <= 0) throw new IllegalArgumentException("No eligible player in rotation");
        double target = random.nextDouble() * total;
        for (PlayerInput player : players) {
            target -= Math.max(0, weight.applyAsDouble(player));
            if (target <= 0) return player;
        }
        return players.getLast();
    }

    private static void validate(TeamInput team) {
        if (team.players() == null || team.players().size() < 10 || team.tactic() == null) {
            throw new IllegalArgumentException("A team needs at least ten players and a tactic");
        }
        if (team.players().stream().filter(PlayerInput::starter).count() != 5) {
            throw new IllegalArgumentException("A team needs exactly five starters");
        }
        if (team.players().stream().mapToInt(PlayerInput::rotationMinutes).sum() != 240
                || team.players().stream().anyMatch(player -> player.rotationMinutes() < 0
                || player.rotationMinutes() > MAX_MINUTES)) {
            throw new IllegalArgumentException("Regular-time rotation must total 240 minutes");
        }
        if (team.players().stream().map(PlayerInput::id).distinct().count() != team.players().size()) {
            throw new IllegalArgumentException("Player IDs must be unique");
        }
    }

    private static int sum(List<Integer> values) { return values.stream().mapToInt(Integer::intValue).sum(); }
    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static final class MutableStat {
        private final PlayerInput player;
        private int secondsPlayed, points, rebounds, assists, steals, blocks, turnovers, fouls;
        private int fieldGoalsMade, fieldGoalsAttempted, threePointersMade, threePointersAttempted;
        private int freeThrowsMade, freeThrowsAttempted;

        private MutableStat(PlayerInput player) {
            this.player = player;
            secondsPlayed = player.rotationMinutes() * 60;
        }
        private PlayerResult result() {
            return new PlayerResult(player.id(), player.starter(), secondsPlayed, points, rebounds,
                    assists, steals, blocks, turnovers, fouls, fieldGoalsMade, fieldGoalsAttempted,
                    threePointersMade, threePointersAttempted, freeThrowsMade, freeThrowsAttempted);
        }
    }
}
