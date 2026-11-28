package com.nbagm.repository;

import com.nbagm.entity.GamePlayer;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.UUID;

public interface GamePlayerRepository extends JpaRepository<GamePlayer, Long> {
    @EntityGraph(attributePaths = "source")
    List<GamePlayer> findBySaveIdAndTeamCode(UUID saveId, String teamCode);

    @EntityGraph(attributePaths = "source")
    List<GamePlayer> findBySaveIdAndTeamCodeOrderById(UUID saveId, String teamCode);

    @EntityGraph(attributePaths = "source")
    List<GamePlayer> findBySaveIdOrderById(UUID saveId);

    @Query("select p.teamCode from GamePlayer p where p.save.id = :saveId and p.teamCode <> :controlled "
            + "group by p.teamCode having count(p) < :maximum order by p.teamCode")
    List<String> findClubsWithRosterRoom(@Param("saveId") UUID saveId, @Param("controlled") String controlled,
                                        @Param("maximum") int maximum);
}
