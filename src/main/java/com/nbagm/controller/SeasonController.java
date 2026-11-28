package com.nbagm.controller;

import com.nbagm.entity.MatchType;
import com.nbagm.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/saves/{saveId}/season")
public class SeasonController {
    private final SeasonService seasons;
    private final PlayerStatisticsService playerStats;
    private final GameArchiveService archive;
    private final SeasonWriteGuard writes;

    public SeasonController(SeasonService seasons, PlayerStatisticsService playerStats, GameArchiveService archive,
                            SeasonWriteGuard writes) {
        this.seasons = seasons; this.playerStats = playerStats;
        this.archive = archive;
        this.writes = writes;
    }

    @GetMapping("/final-results")
    public GameArchiveService.Summary finalResults(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                                   @PathVariable UUID saveId) {
        return archive.summary(key, saveId);
    }

    @GetMapping
    public SeasonService.Dashboard dashboard(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                             @PathVariable UUID saveId) {
        return seasons.dashboard(key, saveId);
    }

    @GetMapping("/schedule")
    public List<SeasonService.ScheduleGameView> schedule(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @RequestParam(required = false) String team,
            @RequestParam(required = false) MatchType type, @RequestParam(required = false) Integer year) {
        return seasons.schedule(key, saveId, team, type, year);
    }

    @GetMapping("/standings")
    public Map<String, List<StandingsService.StandingView>> standings(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @RequestParam(required = false) Integer year) {
        return seasons.standings(key, saveId, year);
    }

    @GetMapping("/player-stats")
    public List<PlayerStatisticsService.PlayerSeasonStat> playerStats(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId,
            @RequestParam(defaultValue = "REGULAR_SEASON") MatchType type,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "POINTS") String sort,
            @RequestParam(required = false) Integer year) {
        return playerStats.statistics(saveId, seasons.seasonYear(key, saveId, year), type, search, sort);
    }

    @PostMapping("/advance")
    public SeasonService.Dashboard advance(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId,
                                           @RequestBody SeasonService.AdvanceRequest request) {
        return writes.run(() -> seasons.advance(key, saveId, request));
    }

    @PostMapping("/games/{gameId}/simulate")
    public SeasonService.Dashboard simulate(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                            @PathVariable UUID saveId, @PathVariable UUID gameId) {
        return writes.run(() -> seasons.simulateGame(key, saveId, gameId));
    }

    @GetMapping("/playoffs")
    public List<SeasonService.SeriesView> playoffs(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @RequestParam(required = false) Integer year) {
        return seasons.playoffs(key, saveId, year);
    }

    @PostMapping("/playoffs/series/{seriesId}/skip")
    public SeasonService.Dashboard skipSeries(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @PathVariable UUID seriesId) {
        return writes.run(() -> seasons.skipSeries(key, saveId, seriesId));
    }

    @PostMapping("/playoffs/skip")
    public SeasonService.Dashboard skipPlayoffs(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId) {
        return writes.run(() -> seasons.skipPlayoffs(key, saveId));
    }
}
