package com.nbagm.controller;

import com.nbagm.dto.Catalog;
import com.nbagm.entity.Player;
import com.nbagm.entity.Team;
import com.nbagm.repository.PlayerRepository;
import com.nbagm.repository.TeamRepository;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private final TeamRepository teams;
    private final PlayerRepository players;

    public CatalogController(TeamRepository teams, PlayerRepository players) {
        this.teams = teams;
        this.players = players;
    }

    @GetMapping("/teams")
    public List<Team> teams() {
        return teams.findAll(Sort.by("conference", "name"));
    }

    @GetMapping("/players")
    public List<Catalog.Player> players(@RequestParam(required = false) String team,
                                         @RequestParam(required = false) String position,
                                         @RequestParam(required = false) String entryType,
                                         @RequestParam(required = false) Integer entryYear) {
        return players.findAll(Sort.by("name", "id")).stream().map(Player::data)
                .filter(p -> !"REPLACEMENT".equals(p.entryType()))
                .filter(p -> team == null || team.equalsIgnoreCase(p.teamCode()))
                .filter(p -> position == null || position.equalsIgnoreCase(p.position()))
                .filter(p -> entryType == null || entryType.equalsIgnoreCase(p.entryType()))
                .filter(p -> entryYear == null || entryYear == p.entryYear())
                .toList();
    }

    @GetMapping("/players/{id}")
    public Catalog.Player player(@PathVariable String id) {
        return players.findById(id).map(Player::data).filter(p -> !"REPLACEMENT".equals(p.entryType()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
}
