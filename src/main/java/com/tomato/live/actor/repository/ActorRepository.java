package com.tomato.live.actor.repository;

import com.tomato.live.actor.entity.Actor;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ActorRepository extends JpaRepository<Actor, String> {

    @Query(
            value = "SELECT * FROM actors WHERE id = :riderId FOR UPDATE",
            nativeQuery = true
    )
    Optional<Actor> findByIdForUpdate(
            @Param("riderId") String riderId
    );

    List<Actor> findByRoleAndLatIsNotNullAndLngIsNotNullAndLastSeenAfter(
            String role,
            LocalDateTime lastSeen
    );
}