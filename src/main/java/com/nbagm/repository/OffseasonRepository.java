package com.nbagm.repository;

import com.nbagm.entity.Offseason;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OffseasonRepository extends JpaRepository<Offseason, Long> {
    Optional<Offseason> findBySaveIdAndCompletedYear(UUID saveId, int year);
    List<Offseason> findBySaveIdOrderByCompletedYearDesc(UUID saveId);
}
