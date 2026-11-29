package com.nbagm.repository;

import com.nbagm.entity.GameMatch;
import com.nbagm.entity.MatchType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface GameMatchRepository extends JpaRepository<GameMatch, UUID> {
    Optional<GameMatch> findBySaveIdAndGameDateAndHomeTeamCodeAndAwayTeamCode(
            UUID saveId, LocalDate gameDate, String homeTeamCode, String awayTeamCode);
    Optional<GameMatch> findBySaveIdAndGameDateAndHomeTeamCodeAndAwayTeamCodeAndMatchType(
            UUID saveId, LocalDate gameDate, String homeTeamCode, String awayTeamCode, MatchType type);
    Optional<GameMatch> findByScheduledGameId(UUID scheduledGameId);
    Optional<GameMatch> findFirstBySaveIdAndHomeTeamCodeAndAwayTeamCodeAndMatchTypeIsNullOrderByGameDateAsc(
            UUID saveId, String homeTeamCode, String awayTeamCode);
    List<GameMatch> findBySaveIdAndMatchTypeOrderByGameDateAsc(UUID saveId, MatchType type);
    List<GameMatch> findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAsc(UUID saveId, int year, MatchType type);
    List<GameMatch> findBySaveIdOrderByCompletedAtDesc(UUID saveId);
    Optional<GameMatch> findByIdAndSaveId(UUID id, UUID saveId);

    @Query("""
            select m from GameMatch m where m.save.id = :saveId
            and (:year is null or m.seasonEndYear = :year or (:year = 2019 and m.seasonEndYear = 0))
            and (:team is null or m.homeTeamCode = :team or m.awayTeamCode = :team)
            and (:type is null or m.matchType = :type or (:legacyPractice = true and m.matchType is null))
            """)
    Page<GameMatch> history(@Param("saveId") UUID saveId, @Param("year") Integer year,
                            @Param("team") String team, @Param("type") MatchType type,
                            @Param("legacyPractice") boolean legacyPractice, Pageable pageable);
}
