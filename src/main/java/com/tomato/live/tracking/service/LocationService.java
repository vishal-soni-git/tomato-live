package com.tomato.live.tracking.service;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.tracking.dto.LocationRequest;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Map;

@Service
public class LocationService {

    private final ActorRepository actorRepository;
    private final StringRedisTemplate redisTemplate;

    public LocationService(
            ActorRepository actorRepository,
            StringRedisTemplate redisTemplate
    ) {
        this.actorRepository = actorRepository;
        this.redisTemplate = redisTemplate;
    }

    @Transactional
    public void updateLocation(String riderId, LocationRequest request) {

        Actor rider = actorRepository.findById(riderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Rider not found"
                ));

        if (!"RIDER".equals(rider.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only riders can update location"
            );
        }

        LocalDateTime now = LocalDateTime.now();

        rider.setLat(request.lat());
        rider.setLng(request.lng());
        rider.setLastSeen(now);

        actorRepository.save(rider);

        String redisKey = "RIDER:LOCATION:" + riderId;

        redisTemplate.opsForHash().putAll(redisKey, Map.of(
                "lat", request.lat().toString(),
                "lng", request.lng().toString(),
                "updatedAt", now.toString()
        ));

        redisTemplate.expire(redisKey, Duration.ofSeconds(60));

        // Maintain the Redis GEO index for nearby rider searches.
        redisTemplate.opsForGeo().add(
                "RIDER:GEO",
                new org.springframework.data.geo.Point(
                        request.lng(),
                        request.lat()
                ),
                riderId
        );
    }
}
