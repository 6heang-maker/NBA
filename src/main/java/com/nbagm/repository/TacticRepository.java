package com.nbagm.repository;

import com.nbagm.entity.Tactic;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface TacticRepository extends JpaRepository<Tactic, Long> {
    Optional<Tactic> findBySaveIdAndTeamCode(UUID saveId, String teamCode);
}
