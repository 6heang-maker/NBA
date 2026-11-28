package com.nbagm.repository;

import com.nbagm.entity.RookieRight;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RookieRightRepository extends JpaRepository<RookieRight, Long> {
    @EntityGraph(attributePaths = {"player", "player.source", "pick", "pick.source"})
    List<RookieRight> findByOffseasonIdOrderByPickNumber(Long offseasonId);

    @EntityGraph(attributePaths = {"player", "player.source", "pick", "pick.source"})
    Optional<RookieRight> findByIdAndOffseasonSaveId(Long id, UUID saveId);
}
