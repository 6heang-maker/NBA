package com.nbagm.repository;

import com.nbagm.entity.GameMatch;
import com.nbagm.entity.MatchType;
import org.springframework.data.jpa.repository.JpaRepository;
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
}
