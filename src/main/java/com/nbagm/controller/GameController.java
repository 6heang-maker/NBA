package com.nbagm.controller;

import com.nbagm.entity.SaveGame;
import com.nbagm.service.GameService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class GameController {
    private final GameService service;

    public GameController(GameService service) {
        this.service = service;
    }

    @GetMapping("/catalog")
    public GameService.CatalogStatus catalog() {
        return service.catalogStatus();
    }

    @PostMapping("/saves")
    @ResponseStatus(HttpStatus.CREATED)
    public SaveGame create(@RequestHeader(value = "X-Save-Key", required = false) String key) {
        return service.create(key);
    }

    @GetMapping("/saves")
    public List<SaveGame> list(@RequestHeader(value = "X-Save-Key", required = false) String key) {
        return service.list(key);
    }

    @GetMapping("/saves/{id}")
    public GameService.GameView load(@RequestHeader(value = "X-Save-Key", required = false) String key,
                                    @PathVariable UUID id) {
        return service.load(key, id);
    }
}
