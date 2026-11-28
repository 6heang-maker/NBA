package com.nbagm.repository;

import com.nbagm.entity.PlayoffRound;
import com.nbagm.entity.PlayoffSeries;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.*;

public interface PlayoffSeriesRepository extends JpaRepository<PlayoffSeries, UUID> {
    @Query("""
            select p from PlayoffSeries p where p.save.id=:saveId and coalesce(p.seasonEndYear,2019)=:year
            order by p.playoffRound, p.conference, p.bracketOrder
            """)
    List<PlayoffSeries> forSeason(UUID saveId, int year);
    @Query("""
            select p from PlayoffSeries p where p.save.id=:saveId and coalesce(p.seasonEndYear,2019)=:year
            and p.playoffRound=:round
            """)
    List<PlayoffSeries> inRound(UUID saveId, int year, PlayoffRound round);
    Optional<PlayoffSeries> findByIdAndSaveId(UUID id, UUID saveId);
}
