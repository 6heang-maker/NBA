package com.nbagm.service;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nbagm.dto.Catalog;
import com.nbagm.entity.CatalogVersion;
import com.nbagm.entity.DraftPick;
import com.nbagm.entity.Player;
import com.nbagm.entity.Team;
import com.nbagm.repository.*;
import jakarta.persistence.EntityManager;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class CatalogService implements ApplicationRunner {
    public static final LocalDate OPENING_DATE = LocalDate.of(2018, 10, 16);

    private final TeamRepository teams;
    private final PlayerRepository players;
    private final DraftPickRepository picks;
    private final EntityManager entityManager;
    private final ObjectMapper mapper;
    private final String catalogFile;

    public CatalogService(TeamRepository teams, PlayerRepository players, DraftPickRepository picks,
                          EntityManager entityManager, ObjectMapper mapper,
                          @Value("${nba.catalog.file}") String catalogFile) {
        this.teams = teams;
        this.players = players;
        this.picks = picks;
        this.entityManager = entityManager;
        this.mapper = mapper;
        this.catalogFile = catalogFile;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        List<Team> teamList;
        try (var reader = new BufferedReader(new InputStreamReader(
                new ClassPathResource("teams.csv").getInputStream(), StandardCharsets.UTF_8))) {
            teamList = reader.lines().map(line -> line.split(",", -1))
                    .map(row -> new Team(row[0], row[1], row[2])).toList();
        }
        if (teams.count() == 0) {
            teams.saveAll(teamList);
        }
        if (catalogFile.isBlank()) {
            return;
        }

        byte[] json = Files.readAllBytes(Path.of(catalogFile));
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        var existing = entityManager.find(CatalogVersion.class, "opening");
        if (existing != null) {
            require(digest.equals(existing.getDigest()), "This database already has a different opening catalog");
            return;
        }

        var catalog = mapper.readerFor(Catalog.class)
                .with(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .without(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .<Catalog>readValue(json);
        var codes = teamList.stream().map(Team::getCode).collect(Collectors.toSet());
        validate(catalog, codes);

        entityManager.persist(new CatalogVersion("opening", digest, catalog.source(), catalog.reuseBasis(),
                catalog.ratingsBasis(), catalog.entryYearBasis(), catalog.dataKind()));
        entityManager.flush();
        players.saveAll(catalog.players().stream().map(Player::new).toList());
        var allPicks = new LinkedHashMap<String, Catalog.PickTransfer>();
        for (int year = 2019; year <= 2021; year++) {
            for (int round = 1; round <= 2; round++) {
                for (String code : codes) {
                    var pick = new Catalog.PickTransfer(year, round, code, code);
                    allPicks.put(DraftPick.key(pick), pick);
                }
            }
        }
        for (var transfer : catalog.pickTransfers()) {
            allPicks.put(DraftPick.key(transfer), transfer);
        }
        picks.saveAll(allPicks.values().stream().map(DraftPick::new).toList());
    }

    private void validate(Catalog catalog, Set<String> codes) {
        require(catalog != null && hasText(catalog.source()) && hasText(catalog.reuseBasis())
                && hasText(catalog.ratingsBasis())
                && "SEASON_END_YEAR".equals(catalog.entryYearBasis())
                && OPENING_DATE.equals(catalog.openingDate()) && catalog.players() != null
                && catalog.pickTransfers() != null,
                "Catalog requires source, reuse basis, ratings basis, SEASON_END_YEAR convention, opening date, players and pick transfers");

        var ids = new HashSet<String>();
        var rosterCounts = new HashMap<String, Integer>();
        var draftCounts = new HashMap<Integer, Integer>();
        require(catalog.dataKind() == null || Set.of("REAL", "FICTIONAL").contains(catalog.dataKind()), "Invalid catalog data kind");
        for (var player : catalog.players()) {
            require(player != null && hasText(player.id()) && player.id().length() <= 100
                    && ids.add(player.id()), "Missing or duplicate player ID");
            require(hasText(player.name()) && player.name().length() <= 255
                    && player.position() != null && player.position().matches("PG|SG|SF|PF|C|G|F|GF|FG|FC|CF")
                    && player.age() >= 14 && player.age() <= 60 && player.heightInches() > 0
                    && player.weightPounds() > 0 && player.ratings() != null && player.ratings().isValid(),
                    "Invalid profile for " + player.id());
            require(player.entryType() != null, "Missing entry type for " + player.id());
            switch (player.entryType()) {
                case "ROSTER" -> {
                    require(player.teamCode() != null && codes.contains(player.teamCode())
                            && player.salary() > 0 && player.salary() <= Integer.MAX_VALUE
                            && player.contractEndYear() >= 2019 && player.entryYear() == 2019,
                            "Invalid opening contract for " + player.id());
                    rosterCounts.merge(player.teamCode(), 1, Integer::sum);
                }
                case "FA", "DRAFT", "DEBUT" -> {
                    require(player.teamCode() == null && player.salary() == 0 && player.contractEndYear() == 0,
                            "Unassigned player cannot have an opening contract: " + player.id());
                    boolean validYear = switch (player.entryType()) {
                        case "FA" -> player.entryYear() == 2019;
                        case "DRAFT" -> player.entryYear() >= 2019 && player.entryYear() <= 2021;
                        default -> player.entryYear() >= 2020 && player.entryYear() <= 2022;
                    };
                    require(validYear, "Invalid entry year for " + player.id());
                    if ("DRAFT".equals(player.entryType())) draftCounts.merge(player.entryYear(), 1, Integer::sum);
                }
                default -> throw new IllegalArgumentException("Invalid entry type for " + player.id());
            }
        }

        for (String code : codes) {
            int count = rosterCounts.getOrDefault(code, 0);
            require(count >= 10 && count <= 15, code + " needs 10–15 opening roster players");
        }
        for (int year = 2019; year <= 2021; year++) {
            require(draftCounts.getOrDefault(year, 0) >= 60, year + " needs at least 60 eligible draft players");
        }

        var pickKeys = new HashSet<String>();
        for (var transfer : catalog.pickTransfers()) {
            require(transfer != null && transfer.year() >= 2019 && transfer.year() <= 2021
                    && (transfer.round() == 1 || transfer.round() == 2)
                    && transfer.originalTeam() != null && transfer.ownerTeam() != null
                    && codes.contains(transfer.originalTeam()) && codes.contains(transfer.ownerTeam())
                    && pickKeys.add(DraftPick.key(transfer)), "Invalid or duplicate pick transfer");
        }
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void require(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }
}
