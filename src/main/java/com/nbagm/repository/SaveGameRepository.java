package com.nbagm.repository;

import com.nbagm.entity.SaveGame;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SaveGameRepository extends JpaRepository<SaveGame, UUID> {
    List<SaveGame> findByOwnerHashOrderByCreatedAtDesc(String ownerHash);
    Optional<SaveGame> findByIdAndOwnerHash(UUID id, String ownerHash);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from SaveGame s where s.id = :id and s.ownerHash = :ownerHash")
    Optional<SaveGame> findOwnedForUpdate(@Param("id") UUID id, @Param("ownerHash") String ownerHash);
}
