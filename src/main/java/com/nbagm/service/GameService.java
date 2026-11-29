package com.nbagm.service;

import com.nbagm.entity.GamePick;
import com.nbagm.entity.GamePlayer;
import com.nbagm.entity.Player;
import com.nbagm.entity.SaveGame;
import com.nbagm.repository.*;
import com.nbagm.season.SeasonRules;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Service
public class GameService {
    private final TeamRepository teams;
    private final PlayerRepository players;
    private final DraftPickRepository picks;
    private final CatalogVersionRepository catalog;
    private final SaveGameRepository saves;
    private final GamePlayerRepository gamePlayers;
    private final GamePickRepository gamePicks;
    private final LineupService lineups;
    private final SeasonInitializer seasons;

    public GameService(TeamRepository teams, PlayerRepository players, DraftPickRepository picks,
                       CatalogVersionRepository catalog, SaveGameRepository saves,
                       GamePlayerRepository gamePlayers, GamePickRepository gamePicks,
                       LineupService lineups, SeasonInitializer seasons) {
        this.teams = teams;
        this.players = players;
        this.picks = picks;
        this.catalog = catalog;
        this.saves = saves;
        this.gamePlayers = gamePlayers;
        this.gamePicks = gamePicks;
        this.lineups = lineups;
        this.seasons = seasons;
    }

    public boolean ready() {
        return catalog.existsById("opening");
    }

    public CatalogStatus catalogStatus() {
        return catalog.findById("opening").map(version -> new CatalogStatus(true, version.getDataKind(), version.getSource()))
                .orElseGet(() -> new CatalogStatus(false, null, null));
    }

    public record CatalogStatus(boolean ready, String dataKind, String source) {}

    public static void requirePlaying(SaveGame save) {
        if (save.isFinished()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "네 시즌을 마친 저장입니다. 이전 기록을 조회할 수 있습니다.");
        }
    }

    @Transactional
    public SaveGame create(String key) {
        return create(key, null);
    }

    @Transactional
    public SaveGame create(String key, String teamCode) {
        String owner = ownerHash(key);
        if (!ready()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "선수 데이터 준비가 끝난 뒤 새 게임을 시작하세요.");
        }

        var teamList = teams.findAll();
        var team = teamCode == null ? teamList.get(ThreadLocalRandom.current().nextInt(teamList.size()))
                : teams.findById(teamCode).orElseThrow(
                        () -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "선택한 구단을 확인하세요."));
        var save = saves.save(new SaveGame(owner, team.getCode()));
        long salaryCap = SeasonRules.forYear(save.getSeasonEndYear()).salaryCap();
        var openingPlayers = players.findAll().stream()
                .filter(player -> Set.of("ROSTER", "FA").contains(player.data().entryType())).toList();
        Map<String, Long> payrolls = openingPlayers.stream().map(Player::data)
                .filter(player -> player.teamCode() != null)
                .collect(Collectors.groupingBy(com.nbagm.dto.Catalog.Player::teamCode,
                        Collectors.summingLong(com.nbagm.dto.Catalog.Player::salary)));

        var savedPlayers = gamePlayers.saveAllAndFlush(openingPlayers.stream().map(player -> {
            var data = player.data();
            long payroll = data.teamCode() == null ? 0 : payrolls.get(data.teamCode());
            long salary = data.salary();
            if (payroll > salaryCap) {
                salary = Math.max(1, salary * (salaryCap - 15) / payroll);
            }
            return new GamePlayer(save, player, salary);
        }).toList());
        lineups.configureAll(save, savedPlayers);
        gamePicks.saveAll(picks.findAll().stream().map(pick -> new GamePick(save, pick)).toList());
        seasons.ensureInitialized(save);
        return save;
    }

    public List<SaveGame> list(String key) {
        return saves.findByOwnerHashOrderByCreatedAtDesc(ownerHash(key));
    }

    @Transactional(readOnly = true)
    public GameView load(String key, UUID id) {
        var save = ownedSave(key, id);
        var roster = roster(save, save.getTeamCode());
        return new GameView(save, roster.roster(), roster.payroll(), roster.salaryCap());
    }

    @Transactional(readOnly = true)
    public TeamRosterView teamRoster(String key, UUID id, String teamCode) {
        var save = ownedSave(key, id);
        if (!teams.existsById(teamCode)) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "구단을 찾을 수 없습니다.");
        return roster(save, teamCode);
    }

    private SaveGame ownedSave(String key, UUID id) {
        return saves.findByIdAndOwnerHash(id, ownerHash(key))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "저장된 게임을 찾을 수 없습니다."));
    }

    private TeamRosterView roster(SaveGame save, String teamCode) {
        var roster = gamePlayers.findBySaveIdAndTeamCode(save.getId(), teamCode).stream()
                .map(GamePlayer::view).sorted(Comparator.comparing(GamePlayer.View::name)).toList();
        return new TeamRosterView(teamCode, roster, roster.stream().mapToLong(GamePlayer.View::salary).sum(),
                SeasonRules.forYear(save.rosterSeasonEndYear()).salaryCap());
    }

    public record GameView(SaveGame save, List<GamePlayer.View> roster, long payroll, long salaryCap) {}
    public record TeamRosterView(String teamCode, List<GamePlayer.View> roster, long payroll, long salaryCap) {}

    public static String ownerHash(String key) {
        if (key == null || !key.matches("[a-f0-9]{64}")) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A valid save key is required");
        }
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
