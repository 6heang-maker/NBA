package com.nbagm.service;

import com.nbagm.entity.*;
import com.nbagm.repository.GamePlayerRepository;
import com.nbagm.repository.TacticRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class LineupService {
    private static final List<String> POSITIONS = List.of("PG", "SG", "SF", "PF", "C");
    private final GamePlayerRepository players;
    private final TacticRepository tactics;

    public LineupService(GamePlayerRepository players, TacticRepository tactics) {
        this.players = players;
        this.tactics = tactics;
    }

    public void configureAll(SaveGame save, List<GamePlayer> savedPlayers) {
        savedPlayers.stream().filter(player -> player.getTeamCode() != null)
                .collect(Collectors.groupingBy(GamePlayer::getTeamCode)).forEach((team, roster) -> {
                    autoConfigure(roster);
                    tactics.save(automaticTactic(save, team, roster));
                });
        players.flush();
    }

    public void ensureConfigured(SaveGame save, String teamCode, List<GamePlayer> roster) {
        boolean rotationValid = roster.stream().filter(GamePlayer::isStarter).count() == 5
                && roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum() == 240
                && roster.stream().noneMatch(player -> player.isStarter() && player.getRotationMinutes() == 0);
        if (!rotationValid) autoConfigure(roster);
        Tactic tactic = tactics.findBySaveIdAndTeamCode(save.getId(), teamCode)
                .orElseGet(() -> tactics.save(automaticTactic(save, teamCode, roster)));
        if (tactic.getOffenseStyle() == OffenseStyle.FEATURED
                && roster.stream().noneMatch(player -> player.getId().equals(tactic.getFeaturedPlayerId()))) {
            tactic.update(OffenseStyle.BALANCED, tactic.getDefenseStyle(), tactic.getPaceStyle(), null);
        }
    }

    public void rosterChanged(SaveGame save, String teamCode, List<GamePlayer> roster) {
        if (!teamCode.equals(save.getTeamCode())) autoConfigure(roster);
        ensureConfigured(save, teamCode, roster);
    }

    private void autoConfigure(List<GamePlayer> roster) {
        if (roster.size() < 5) {
            roster.forEach(player -> player.setRotation(false, 0));
            return;
        }
        Set<Long> selected = new HashSet<>();
        for (String position : POSITIONS) {
            roster.stream().filter(player -> GamePlayer.positionRoles(player.getPosition()).contains(position))
                    .filter(player -> !selected.contains(player.getId()))
                    .max(Comparator.comparingInt((GamePlayer player) -> player.getRatings().overall())
                            .thenComparing(player -> player.getPosition().equals(position)))
                    .ifPresent(player -> selected.add(player.getId()));
        }
        roster.stream().sorted(Comparator.comparingInt((GamePlayer player) -> player.getRatings().overall()).reversed())
                .filter(player -> !selected.contains(player.getId())).limit(5 - selected.size())
                .forEach(player -> selected.add(player.getId()));
        List<GamePlayer> bench = roster.stream().filter(player -> !selected.contains(player.getId()))
                .sorted(Comparator.comparingInt((GamePlayer player) -> player.getRatings().overall()).reversed()).toList();
        int benchCount = Math.min(5, bench.size());
        int starterTotal = 240 - 14 * benchCount;
        roster.forEach(player -> player.setRotation(false, 0));
        List<GamePlayer> starters = roster.stream().filter(player -> selected.contains(player.getId()))
                .sorted(Comparator.comparing(GamePlayer::getId)).toList();
        for (int i = 0; i < starters.size(); i++) {
            starters.get(i).setRotation(true, starterTotal / 5 + (i < starterTotal % 5 ? 1 : 0));
        }
        bench.stream().limit(benchCount).forEach(player -> player.setRotation(false, 14));
    }

    private Tactic automaticTactic(SaveGame save, String team, List<GamePlayer> roster) {
        double inside = average(roster, rating -> rating.inside());
        double three = average(roster, rating -> rating.threePoint());
        double speed = average(roster, rating -> rating.speed());
        double defense = average(roster, rating -> rating.defense());
        double rebound = average(roster, rating -> rating.rebounding());
        OffenseStyle offense = three > inside + 4 ? OffenseStyle.THREE_POINT
                : inside > three + 7 ? OffenseStyle.INSIDE : OffenseStyle.BALANCED;
        DefenseStyle defensive = rebound + defense > 142 ? DefenseStyle.PAINT
                : speed > 73 ? DefenseStyle.PRESS : DefenseStyle.NORMAL;
        PaceStyle pace = speed > 73 ? PaceStyle.FAST : speed < 64 ? PaceStyle.SLOW : PaceStyle.NORMAL;
        return new Tactic(save, team, offense, defensive, pace, null);
    }

    private static double average(List<GamePlayer> roster, java.util.function.ToIntFunction<Ratings> getter) {
        return roster.stream().filter(player -> player.getRotationMinutes() > 0)
                .mapToInt(player -> getter.applyAsInt(player.getRatings())).average().orElse(60);
    }

    @Transactional
    public List<GamePlayer.View> update(UUID saveId, String teamCode, List<RotationRequest> rotation) {
        if (rotation == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rotation is required");
        }
        List<GamePlayer> roster = players.findBySaveIdAndTeamCodeOrderById(saveId, teamCode);
        if (roster.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Roster not found");
        Map<Long, RotationRequest> requested = rotation.stream().collect(Collectors.toMap(
                RotationRequest::playerId, value -> value, (left, right) -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Duplicate player in rotation");
                }));
        if (requested.size() != roster.size()
                || roster.stream().anyMatch(player -> !requested.containsKey(player.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rotation must include every roster player");
        }
        if (rotation.stream().filter(RotationRequest::starter).count() != 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exactly five starters are required");
        }
        if (rotation.stream().mapToInt(RotationRequest::minutes).sum() != 240
                || rotation.stream().anyMatch(item -> item.minutes() < 0 || item.minutes() > 48
                || item.starter() && item.minutes() == 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Minutes must be between 0 and 48 and total exactly 240");
        }
        roster.forEach(player -> {
            RotationRequest item = requested.get(player.getId());
            player.setRotation(item.starter(), item.minutes());
        });
        return roster.stream().map(GamePlayer::view).toList();
    }

    public record RotationRequest(Long playerId, boolean starter, int minutes) {}
}
