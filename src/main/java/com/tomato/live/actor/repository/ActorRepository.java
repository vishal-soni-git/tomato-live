package com.tomato.live.actor.repository;

import com.tomato.live.actor.entity.Actor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;

public interface ActorRepository extends JpaRepository<Actor, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @org.springframework.data.jpa.repository.Query(
            "SELECT a FROM Actor a WHERE a.id = :riderId"
    )
    java.util.Optional<Actor> findByIdForUpdate(
            @Param("riderId") String riderId
    );

    List<Actor> findByRoleAndLatIsNotNullAndLngIsNotNullAndLastSeenAfter(
            String role, LocalDateTime lastSeen
    );
}
