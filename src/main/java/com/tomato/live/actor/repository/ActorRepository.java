package com.tomato.live.actor.repository;

import com.tomato.live.actor.entity.Actor;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

public interface ActorRepository extends JpaRepository<Actor, String> {
    List<Actor> findByRoleAndLatIsNotNullAndLngIsNotNullAndLastSeenAfter(
            String role, LocalDateTime lastSeen
    );
}
