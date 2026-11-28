package com.nbagm.repository;

import com.nbagm.entity.FreeAgentContest;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FreeAgentContestRepository extends JpaRepository<FreeAgentContest, Long> {
    Optional<FreeAgentContest> findBySaveIdAndPlayerIdAndResolvedOnIsNull(UUID saveId, Long playerId);
    List<FreeAgentContest> findBySaveIdAndResolvedOnIsNull(UUID saveId);
    @EntityGraph(attributePaths = {"player", "player.source"})
    List<FreeAgentContest> findBySaveIdOrderByOpenedOnDescIdDesc(UUID saveId);
    @EntityGraph(attributePaths = {"player", "player.source"})
    List<FreeAgentContest> findBySaveIdAndResolvedOnIsNullAndClosesOnLessThanEqualOrderByClosesOnAscIdAsc(
            UUID saveId, LocalDate date);
}
