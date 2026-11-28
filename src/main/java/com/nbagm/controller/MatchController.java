package com.nbagm.controller;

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
}
