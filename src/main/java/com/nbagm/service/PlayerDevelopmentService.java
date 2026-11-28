package com.nbagm.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nbagm.entity.*;
import com.nbagm.repository.PlayerDevelopmentRepository;
import com.nbagm.repository.PlayerStatRepository;
import com.nbagm.season.DevelopmentRules;
import com.nbagm.season.DevelopmentRules.Usage;
import org.springframework.stereotype.Service;
import java.util.*;

@Service
public class PlayerDevelopmentService {
    private final PlayerStatRepository stats;
    private final PlayerDevelopmentRepository reports;
    private final MarketStateService market;
    private final LineupService lineups;
    private final ObjectMapper mapper;

    public PlayerDevelopmentService(PlayerStatRepository stats, PlayerDevelopmentRepository reports,
                                    MarketStateService market, LineupService lineups, ObjectMapper mapper) {
        this.stats = stats;
        this.reports = reports;
        this.market = market;
        this.lineups = lineups;
        this.mapper = mapper;
    }

    void apply(SaveGame save, Offseason offseason) {
        int year = offseason.getCompletedYear();
        Map<Long, Usage> season = new HashMap<>();
        for (var stat : stats.developmentTotals(save.getId(), year, MatchType.REGULAR_SEASON)) {
            season.put(stat.getPlayerId(), new Usage(stat.getSeconds(), stat.getPoints(), stat.getRebounds(),
                    stat.getAssists(), stat.getTurnovers()));
        }
        var original = market.rosters(save);
        List<PlayerDevelopment> changes = new ArrayList<>();
        for (GamePlayer player : original.all().values()) {
            if (player.isRetired()) continue;
            Usage usage = season.getOrDefault(player.getId(), Usage.NONE);
            Random random = new Random(save.getId().getLeastSignificantBits() ^ (31L * year) ^ player.getId());
            changes.add(develop(player, offseason, year, usage, random));
        }
        reports.saveAll(changes);
        original.byTeam().forEach((code, roster) -> lineups.ensureConfigured(save, code,
                roster.stream().filter(player -> code.equals(player.getTeamCode())).toList()));
    }

    private PlayerDevelopment develop(GamePlayer player, Offseason offseason, int year, Usage usage, Random random) {
        String previousTeam = player.getTeamCode();
        Ratings before = player.getRatings();
        int ageBefore = player.getAge();
        long beforeSalary = player.getSalary();
        int beforeExpiry = player.getContractEndYear();
        Ratings after = DevelopmentRules.nextRatings(before, ageBefore, usage, random);
        player.develop(after);
        double retirement = DevelopmentRules.retirementChance(player.getAge(), after, usage,
                player.salaryInSeason(year + 1) > 0);
        boolean expired = false;
        boolean extended = false;
        if (random.nextDouble() < retirement) {
            player.retire();
        } else if (previousTeam != null) {
            extended = player.applyExtension(year + 1);
            expired = !extended && beforeExpiry <= year;
            if (expired) player.release();
        }
        return new PlayerDevelopment(offseason, player, previousTeam, ageBefore, encode(before), encode(after),
                usage.seconds(), usage.points(), retirement, expired, extended, beforeSalary, beforeExpiry);
    }

    List<DevelopmentView> report(Offseason offseason) {
        return reports.findByOffseasonIdOrderById(offseason.getId()).stream().map(change -> new DevelopmentView(
                change.getPlayer().getId(), change.getPlayer().getName(), change.getPreviousTeam(), change.getOldAge(),
                change.getAge(), decode(change.getOldRatings()), decode(change.getNewRatings()),
                change.getRegularSeconds(), change.getRegularPoints(), change.getRetirementChance(), change.isRetired(),
                change.isContractExpired(), change.isExtensionApplied(), change.getOldSalary(), change.getOldContractEndYear(),
                change.getNewSalary(), change.getNewContractEndYear())).toList();
    }

    private String encode(Ratings ratings) {
        try {
            return mapper.writeValueAsString(ratings);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot store player ratings", error);
        }
    }

    private Ratings decode(String json) {
        try {
            return mapper.readValue(json, Ratings.class);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot restore player ratings", error);
        }
    }

    public record DevelopmentView(Long playerId, String name, String previousTeam, int oldAge, int age,
                                  Ratings oldRatings, Ratings newRatings, long regularSeconds, long regularPoints,
                                  double retirementChance, boolean retired, boolean contractExpired,
                                  boolean extensionApplied, long oldSalary, int oldContractEndYear, long newSalary,
                                  int newContractEndYear) {}
}
