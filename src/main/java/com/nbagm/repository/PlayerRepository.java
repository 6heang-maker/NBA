package com.nbagm.repository;

import com.nbagm.entity.Player;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface PlayerRepository extends JpaRepository<Player, String> {
    List<Player> findByEntryTypeAndEntryYearOrderById(String type, int year);
}
