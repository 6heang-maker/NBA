package com.nbagm.controller;

import com.nbagm.entity.MatchType;
import com.nbagm.service.MatchService;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/saves/{saveId}")
public class MatchController {
    private final MatchService service;

    public MatchController(MatchService service) { this.service = service; }

    @GetMapping("/matchup")
    public MatchService.MatchupView matchup(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                            @PathVariable UUID saveId, @RequestParam String opponent) {
        return service.matchup(key, saveId, opponent);
    }

    @PutMapping("/lineup")
    public MatchService.MatchupView lineup(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId,
                                           @RequestBody MatchService.LineupRequest request) {
        return service.updateLineup(key, saveId, request);
    }

    @PutMapping("/tactic")
    public MatchService.TacticView tactic(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                          @PathVariable UUID saveId,
                                          @RequestBody MatchService.TacticRequest request) {
        return service.updateTactic(key, saveId, request);
    }

    @PostMapping("/lineup/auto")
    public MatchService.MatchupView auto(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                         @PathVariable UUID saveId, @RequestBody MatchService.AutoLineupRequest request) {
        return service.autoLineup(key, saveId, request);
    }

    @GetMapping("/lineup/needs")
    public MatchService.LineupNeeds needs(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                          @PathVariable UUID saveId) {
        return service.lineupNeeds(key, saveId);
    }

    @PostMapping("/matches")
    public MatchService.MatchView simulate(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                           @PathVariable UUID saveId,
                                           @RequestBody MatchService.SimulateRequest request) {
        return service.simulate(key, saveId, request);
    }

    @GetMapping("/matches")
    public List<MatchService.MatchSummary> list(
            @RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId) {
        return service.list(key, saveId);
    }

    @GetMapping("/matches/{matchId}")
    public MatchService.MatchView detail(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                         @PathVariable UUID saveId, @PathVariable UUID matchId) {
        return service.detail(key, saveId, matchId);
    }

    @GetMapping("/matches/history")
    public MatchService.MatchHistory history(@RequestHeader(value = "X-Save-Key", required = false) String key,
            @PathVariable UUID saveId, @RequestParam(required = false) Integer year,
            @RequestParam(required = false) String team, @RequestParam(required = false) MatchType type,
            @RequestParam(defaultValue = "desc") String sort, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size) {
        return service.history(key, saveId, year, team, type, sort, page, size);
    }
}
