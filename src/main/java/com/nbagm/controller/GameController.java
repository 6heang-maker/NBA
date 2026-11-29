package com.nbagm.controller;

import com.nbagm.entity.SaveGame;
import com.nbagm.service.GameService;
import com.nbagm.service.SeasonWriteGuard;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class GameController {
    private final GameService service;
    private final SeasonWriteGuard writes;

    public GameController(GameService service, SeasonWriteGuard writes) {
        this.service = service;
        this.writes = writes;
    }

    @GetMapping("/catalog")
    public GameService.CatalogStatus catalog() {
        return service.catalogStatus();
    }

    @PostMapping("/saves")
    @ResponseStatus(HttpStatus.CREATED)
    public SaveGame create(@RequestHeader(value = "X-Save-Key", required = false) String key,
                           @RequestBody(required = false) CreateSave request) {
        return writes.run(() -> service.create(key, request == null ? null : request.teamCode()));
    }

    public record CreateSave(String teamCode) {}

    @GetMapping("/saves")
    public List<SaveGame> list(@RequestHeader(value = "X-Save-Key", required = false) String key) {
        return service.list(key);
    }

    @GetMapping("/saves/{id}")
    public GameService.GameView load(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                    @PathVariable UUID id) {
        return service.load(key, id);
    }

    @GetMapping("/saves/{id}/roster")
    public GameService.TeamRosterView roster(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                             @PathVariable UUID id, @RequestParam String team) {
        return service.teamRoster(key, id, team);
    }
}
