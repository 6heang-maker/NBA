package com.nbagm.repository;

import com.nbagm.entity.MatchType;
import com.nbagm.entity.ScheduledGame;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDate;
import java.util.*;

public interface ScheduledGameRepository extends JpaRepository<ScheduledGame, UUID> {
    long countBySaveIdAndSeasonEndYearAndMatchType(UUID saveId, int year, MatchType type);
    long countBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNotNull(UUID saveId, int year, MatchType type);
    List<ScheduledGame> findBySaveIdAndSeasonEndYearAndMatchTypeOrderByGameDateAscScheduleRoundAsc(
            UUID saveId, int year, MatchType type);
    List<ScheduledGame> findBySaveIdAndSeasonEndYearAndCompletedMatchIdIsNullAndGameDateLessThanEqualOrderByGameDateAscScheduleRoundAsc(
            UUID saveId, int year, LocalDate date);
    Optional<ScheduledGame> findByIdAndSaveId(UUID id, UUID saveId);
    Optional<ScheduledGame> findFirstBySaveIdAndSeasonEndYearAndMatchTypeAndCompletedMatchIdIsNullOrderByGameDateAscScheduleRoundAsc(
            UUID saveId, int year, MatchType type);
    Optional<ScheduledGame> findFirstBySaveIdAndPlayoffSeriesIdAndCompletedMatchIdIsNullOrderBySeriesGameNumberAsc(
            UUID saveId, UUID seriesId);

    @Query("select g from ScheduledGame g where g.save.id=:saveId and g.seasonEndYear=:year and g.matchType=:type " +
            "and g.completedMatchId is null and (g.homeTeamCode=:team or g.awayTeamCode=:team) " +
            "order by g.gameDate, g.scheduleRound")
    List<ScheduledGame> findNextForTeam(@Param("saveId") UUID saveId, @Param("year") int year, @Param("type") MatchType type,
                                        @Param("team") String team);
}
