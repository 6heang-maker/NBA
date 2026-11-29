package com.nbagm.service;

import com.nbagm.engine.BasketballGameEngine;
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
    private static final int MAX_MINUTES = BasketballGameEngine.MAX_MINUTES;
    private static final Comparator<GamePlayer> BY_ABILITY =
            Comparator.comparingInt((GamePlayer player) -> player.getRatings().overall()).reversed()
                    .thenComparing(GamePlayer::getId);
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
        if (!validRotation(roster)) {
            if (teamCode.equals(save.getTeamCode())) repairUserRotation(roster);
            else autoConfigure(roster);
        }
        Tactic tactic = tactics.findBySaveIdAndTeamCode(save.getId(), teamCode)
                .orElseGet(() -> tactics.save(automaticTactic(save, teamCode, roster)));
        if (tactic.getOffenseStyle() == OffenseStyle.FEATURED
                && roster.stream().noneMatch(player -> player.getId().equals(tactic.getFeaturedPlayerId())
                        && player.getRotationMinutes() > 0)) {
            tactic.update(OffenseStyle.BALANCED, tactic.getDefenseStyle(), tactic.getPaceStyle(), null);
        }
    }

    public void rosterChanged(SaveGame save, String teamCode, List<GamePlayer> roster) {
        if (!teamCode.equals(save.getTeamCode())) autoConfigure(roster);
        ensureConfigured(save, teamCode, roster);
    }

    private void autoConfigure(List<GamePlayer> roster) {
        if (roster.size() < 6) {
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
        roster.stream().sorted(BY_ABILITY)
                .filter(player -> !selected.contains(player.getId())).limit(5 - selected.size())
                .forEach(player -> selected.add(player.getId()));
        assignMinutes(roster, selected);
    }

    private static void assignMinutes(List<GamePlayer> roster, Set<Long> selected) {
        roster.forEach(player -> player.setRotation(selected.contains(player.getId()), 0));
        autoMinutes(roster);
    }

    private static void autoMinutes(List<GamePlayer> roster) {
        roster.forEach(player -> player.setRotation(player.isStarter(), 0));
        List<GamePlayer> bench = roster.stream().filter(player -> !player.isStarter())
                .sorted(BY_ABILITY).toList();
        int benchCount = Math.min(5, bench.size());
        int starterTotal = 240 - 14 * benchCount;
        List<GamePlayer> starters = roster.stream().filter(GamePlayer::isStarter)
                .sorted(Comparator.comparing(GamePlayer::getId)).toList();
        for (int i = 0; i < starters.size(); i++) {
            starters.get(i).setRotation(true, Math.min(MAX_MINUTES,
                    starterTotal / 5 + (i < starterTotal % 5 ? 1 : 0)));
        }
        bench.stream().limit(benchCount).forEach(player -> player.setRotation(false, 14));
        completeMinutes(roster);
    }

    private static boolean validRotation(List<GamePlayer> roster) {
        return roster.stream().filter(GamePlayer::isStarter).count() == 5
                && roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum() == 240
                && roster.stream().allMatch(player -> player.getRotationMinutes() >= (player.isStarter() ? 1 : 0)
                        && player.getRotationMinutes() <= MAX_MINUTES);
    }

    private void repairUserRotation(List<GamePlayer> roster) {
        if (roster.size() < 6 || roster.stream().noneMatch(player -> player.getRotationMinutes() > 0)) {
            autoConfigure(roster);
            return;
        }
        var priority = roster.stream().sorted(Comparator.comparing(GamePlayer::isStarter).reversed()
                .thenComparing(GamePlayer::getRotationMinutes, Comparator.reverseOrder())
                .thenComparing(player -> player.getRatings().overall(), Comparator.reverseOrder())
                .thenComparing(GamePlayer::getId)).toList();
        for (int i = 0; i < priority.size(); i++) {
            var player = priority.get(i);
            player.setRotation(i < 5, Math.clamp(player.getRotationMinutes(), i < 5 ? 1 : 0, MAX_MINUTES));
        }
        completeMinutes(roster);
    }

    private static void completeMinutes(List<GamePlayer> roster) {
        int remaining = 240 - roster.stream().mapToInt(GamePlayer::getRotationMinutes).sum();
        var fillOrder = roster.stream().sorted(Comparator.comparingInt(GamePlayer::getRotationMinutes)
                .thenComparing(player -> player.getRatings().overall(), Comparator.reverseOrder())
                .thenComparing(GamePlayer::getId)).toList();
        for (GamePlayer player : fillOrder) {
            if (remaining == 0) break;
            int minutes = player.getRotationMinutes();
            int delta = remaining > 0 ? Math.min(remaining, MAX_MINUTES - minutes)
                    : -Math.min(-remaining, minutes - (player.isStarter() ? 1 : 0));
            player.setRotation(player.isStarter(), minutes + delta);
            remaining -= delta;
        }
    }

    public void configureUser(SaveGame save, List<GamePlayer> roster, boolean minutesOnly) {
        if (roster.size() < 6 || minutesOnly && roster.stream().filter(GamePlayer::isStarter).count() != 5) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "선발 5명과 출전 시간을 나눌 후보 선수가 필요합니다.");
        }
        if (minutesOnly) autoMinutes(roster);
        else autoConfigure(roster);
        ensureConfigured(save, save.getTeamCode(), roster);
    }

    public static List<String> missingPositions(List<GamePlayer> roster) {
        return POSITIONS.stream().filter(position -> roster.stream().noneMatch(player ->
                GamePlayer.positionRoles(player.getPosition()).contains(position))).toList();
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
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "출전 시간 설정을 입력하세요.");
        }
        List<GamePlayer> roster = players.findBySaveIdAndTeamCodeOrderById(saveId, teamCode);
        if (roster.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구단의 선수단을 찾을 수 없습니다.");
        Map<Long, RotationRequest> requested = rotation.stream().collect(Collectors.toMap(
                RotationRequest::playerId, value -> value, (left, right) -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "같은 선수를 두 번 설정할 수 없습니다.");
                }));
        if (requested.size() != roster.size()
                || roster.stream().anyMatch(player -> !requested.containsKey(player.getId()))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "현재 선수단의 모든 선수에 대해 출전 시간을 설정하세요.");
        }
        if (rotation.stream().filter(RotationRequest::starter).count() != 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "선발 선수는 정확히 5명이어야 합니다.");
        }
        if (rotation.stream().mapToInt(RotationRequest::minutes).sum() != 240
                || rotation.stream().anyMatch(item -> item.minutes() < 0 || item.minutes() > MAX_MINUTES
                || item.starter() && item.minutes() == 0)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "선수당 최대 40분, 선발은 1분 이상, 팀 합계는 240분이어야 합니다.");
        }
        roster.forEach(player -> {
            RotationRequest item = requested.get(player.getId());
            player.setRotation(item.starter(), item.minutes());
        });
        return roster.stream().map(GamePlayer::view).toList();
    }

    public record RotationRequest(Long playerId, boolean starter, int minutes) {}
}
