package com.tomato.live.actor.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "actors")
public class Actor {

    @Id
    @Column(length = 64)
    private String id;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(nullable = false)
    private Integer capacity = 2;

    private Double lat;

    private Double lng;

    @Column(name = "last_seen")
    private LocalDateTime lastSeen;
}
