package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.PlayerStatRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.function.ToDoubleFunction;

@Service
public class PlayerStatisticsService {
    private final PlayerStatRepository stats;
    public PlayerStatisticsService(PlayerStatRepository stats) { this.stats = stats; }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<PlayerSeasonStat> statistics(UUID saveId, int year, MatchType type, String search, String sort) {
        return statistics(saveId, year, type, search, sort, null);
    }

    List<PlayerSeasonStat> teamLeaders(UUID saveId, int year, String team) {
        return statistics(saveId, year, MatchType.REGULAR_SEASON, null, "POINTS", team).stream()
                .filter(player -> player.games() > 0).limit(5).toList();
    }

    private List<PlayerSeasonStat> statistics(UUID saveId, int year, MatchType type, String search, String sort, String team) {
        if (type == MatchType.PRACTICE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Use regular-season or playoff statistics");
        }
        Map<Long, MutablePlayerStat> totals = new LinkedHashMap<>();
        for (PlayerStat stat : stats.findSeasonStats(saveId, year, type)) {
            if (team != null && !team.equals(stat.getTeamCode())) continue;
            totals.computeIfAbsent(stat.getGamePlayer().getId(), ignored -> new MutablePlayerStat(stat))
                    .add(stat);
        }
        ToDoubleFunction<MutablePlayerStat> metric = switch (sort == null ? "POINTS" : sort.toUpperCase(Locale.ROOT)) {
            case "MINUTES" -> MutablePlayerStat::minutes;
            case "REBOUNDS" -> MutablePlayerStat::rebounds;
            case "ASSISTS" -> MutablePlayerStat::assists;
            case "STEALS" -> MutablePlayerStat::steals;
            case "BLOCKS" -> MutablePlayerStat::blocks;
            case "FG_PERCENTAGE" -> MutablePlayerStat::fieldGoalPercentage;
            case "THREE_PERCENTAGE" -> MutablePlayerStat::threePointPercentage;
            default -> MutablePlayerStat::points;
        };
        List<MutablePlayerStat> ordered = totals.values().stream().sorted(
                Comparator.comparingDouble(metric).reversed()
                        .thenComparing(Comparator.comparingInt(MutablePlayerStat::games).reversed())
                        .thenComparing(MutablePlayerStat::name)).toList();
        String needle = search == null ? "" : search.strip().toLowerCase(Locale.ROOT);
        List<PlayerSeasonStat> result = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i++) {
            MutablePlayerStat player = ordered.get(i);
            if (needle.isEmpty() || player.name().toLowerCase(Locale.ROOT).contains(needle)
                    || player.teamCodes.stream().anyMatch(code -> code.toLowerCase(Locale.ROOT).contains(needle))) {
                result.add(player.view(i + 1));
            }
        }
        return List.copyOf(result);
    }

    public record PlayerSeasonStat(int rank, Long playerId, String name, String position,
                                   String teamCode, int games, int starts, int totalSeconds,
                                   int totalPoints, int totalRebounds, int totalAssists,
                                   int totalSteals, int totalBlocks, int totalTurnovers,
                                   int fieldGoalsMade, int fieldGoalsAttempted,
                                   int threePointersMade, int threePointersAttempted,
                                   int freeThrowsMade, int freeThrowsAttempted,
                                   double minutesPerGame, double pointsPerGame,
                                   double reboundsPerGame, double assistsPerGame,
                                   double stealsPerGame, double blocksPerGame,
                                   double fieldGoalPercentage, double threePointPercentage,
                                   double freeThrowPercentage) {}

    private static final class MutablePlayerStat {
        private final Long playerId;
        private final String name, position;
        private final Set<String> teamCodes = new TreeSet<>();
        private int games, starts, seconds, points, rebounds, assists, steals, blocks, turnovers;
        private int fgm, fga, tpm, tpa, ftm, fta;
        private MutablePlayerStat(PlayerStat stat) {
            playerId = stat.getGamePlayer().getId(); name = stat.getGamePlayer().getName();
            position = stat.getGamePlayer().getPosition();
        }
        private void add(PlayerStat stat) {
            teamCodes.add(stat.getTeamCode());
            if (stat.getSecondsPlayed() > 0) games++;
            if (stat.isStarter() && stat.getSecondsPlayed() > 0) starts++;
            seconds += stat.getSecondsPlayed(); points += stat.getPoints(); rebounds += stat.getRebounds();
            assists += stat.getAssists(); steals += stat.getSteals(); blocks += stat.getBlocks();
            turnovers += stat.getTurnovers(); fgm += stat.getFieldGoalsMade(); fga += stat.getFieldGoalsAttempted();
            tpm += stat.getThreePointersMade(); tpa += stat.getThreePointersAttempted();
            ftm += stat.getFreeThrowsMade(); fta += stat.getFreeThrowsAttempted();
        }
        private String name() { return name; }
        private int games() { return games; }
        private double perGame(int value) { return games == 0 ? 0 : value / (double) games; }
        private double minutes() { return games == 0 ? 0 : seconds / 60.0 / games; }
        private double points() { return perGame(points); }
        private double rebounds() { return perGame(rebounds); }
        private double assists() { return perGame(assists); }
        private double steals() { return perGame(steals); }
        private double blocks() { return perGame(blocks); }
        private double fieldGoalPercentage() { return fga == 0 ? 0 : fgm / (double) fga; }
        private double threePointPercentage() { return tpa == 0 ? 0 : tpm / (double) tpa; }
        private PlayerSeasonStat view(int rank) {
            return new PlayerSeasonStat(rank, playerId, name, position, String.join(" / ", teamCodes), games, starts,
                    seconds, points, rebounds, assists, steals, blocks, turnovers,
                    fgm, fga, tpm, tpa, ftm, fta, minutes(), points(),
                    rebounds(), assists(), steals(), blocks(), fieldGoalPercentage(),
                    threePointPercentage(), fta == 0 ? 0 : ftm / (double) fta);
        }
    }
}
