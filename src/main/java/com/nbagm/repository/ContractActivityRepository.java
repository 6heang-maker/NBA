package com.nbagm.repository;

import com.nbagm.entity.ContractActivity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ContractActivityRepository extends JpaRepository<ContractActivity, Long> {
    List<ContractActivity> findBySaveIdOrderByGameDateDescIdDesc(UUID saveId);
    Optional<ContractActivity> findFirstBySaveIdOrderByIdDesc(UUID saveId);
    List<ContractActivity> findBySaveIdAndIdGreaterThanOrderById(UUID saveId, long id);
}
