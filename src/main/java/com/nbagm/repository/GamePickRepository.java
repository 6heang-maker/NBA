package com.nbagm.repository;

import com.nbagm.entity.GamePick;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface GamePickRepository extends JpaRepository<GamePick, Long> {
    @EntityGraph(attributePaths = "source")
    List<GamePick> findBySaveIdOrderById(UUID saveId);
}
