package com.nbagm.repository;

import com.nbagm.entity.FreeAgentOffer;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface FreeAgentOfferRepository extends JpaRepository<FreeAgentOffer, Long> {
    List<FreeAgentOffer> findByContestIdOrderByTeamCodeAsc(Long contestId);
    List<FreeAgentOffer> findByContestSaveIdOrderByIdAsc(UUID saveId);
    List<FreeAgentOffer> findByContestSaveIdAndStatus(UUID saveId, FreeAgentOffer.Status status);
}
