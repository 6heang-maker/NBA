package com.nbagm.repository;

import com.nbagm.entity.PlayerStat;
import com.nbagm.entity.MatchType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;

public interface PlayerStatRepository extends JpaRepository<PlayerStat, Long> {
    @EntityGraph(attributePaths = {"gamePlayer", "gamePlayer.source"})
    List<PlayerStat> findByMatchIdOrderByTeamCodeAscStarterDescPointsDesc(UUID matchId);

    @EntityGraph(attributePaths = {"gamePlayer", "gamePlayer.source", "match"})
    @Query("select s from PlayerStat s where s.match.save.id=:saveId and s.match.seasonEndYear=:year and s.match.matchType=:type")
    List<PlayerStat> findSeasonStats(@Param("saveId") UUID saveId, @Param("year") int year, @Param("type") MatchType type);

    @Query("""
            select s.gamePlayer.id as playerId, sum(s.secondsPlayed) as seconds, sum(s.points) as points,
                   sum(s.rebounds) as rebounds, sum(s.assists) as assists, sum(s.turnovers) as turnovers
            from PlayerStat s where s.match.save.id=:saveId and s.match.seasonEndYear=:year
                 and s.match.matchType=:type group by s.gamePlayer.id
            """)
    List<SeasonTotals> developmentTotals(@Param("saveId") UUID saveId, @Param("year") int year,
                                         @Param("type") MatchType type);

    interface SeasonTotals {
        Long getPlayerId();
        long getSeconds();
        long getPoints();
        long getRebounds();
        long getAssists();
        long getTurnovers();
    }
}
