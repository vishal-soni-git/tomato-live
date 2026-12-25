package com.tomato.live.evaluation;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.security.JwtService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/eval")
@ConditionalOnProperty(
        prefix = "tomato",
        name = "eval-enabled",
        havingValue = "true"
)
public class EvaluationController {

    private final ActorRepository actorRepository;
    private final JwtService jwtService;

    public EvaluationController(
            ActorRepository actorRepository,
            JwtService jwtService
    ) {
        this.actorRepository = actorRepository;
        this.jwtService = jwtService;
    }

    @PostMapping("/actors")
    public EvaluationResponse createActors(
            @Valid @RequestBody EvaluationRequest request
    ) {
        if (request.riders() > 500 ||
                request.restaurants() > 500 ||
                request.customers() > 500) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Maximum 500 actors per category"
            );
        }

        List<Actor> actors = new ArrayList<>();

        List<ActorToken> riders = createActors(
                "RIDER",
                request.riders(),
                request.rider_capacity(),
                request.near(),
                actors
        );

        List<ActorToken> restaurants = createActors(
                "RESTAURANT",
                request.restaurants(),
                0,
                null,
                actors
        );

        List<ActorToken> customers = createActors(
                "CUSTOMER",
                request.customers(),
                0,
                null,
                actors
        );

        actorRepository.saveAll(actors);

        return new EvaluationResponse(riders, restaurants, customers);
    }

    private List<ActorToken> createActors(
            String role,
            int count,
            int capacity,
            NearLocation near,
            List<Actor> allActors
    ) {
        List<ActorToken> result = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            String id = UUID.randomUUID().toString();

            Actor actor = new Actor();
            actor.setId(id);
            actor.setRole(role);
            actor.setCapacity(role.equals("RIDER") ? capacity : 2);

            if (near != null) {
                actor.setLat(near.lat());
                actor.setLng(near.lng());
            }

            allActors.add(actor);

            String token = jwtService.generateToken(id, role);

            result.add(new ActorToken(
                    id,
                    token,
                    role.equals("RIDER") ? capacity : null
            ));
        }

        return result;
    }

    public record EvaluationRequest(
            @Min(0) int riders,
            @Min(0) int restaurants,
            @Min(0) int customers,
            NearLocation near,
            @Min(1) int rider_capacity
    ) {}

    public record NearLocation(
            double lat,
            double lng
    ) {}

    public record ActorToken(
            String id,
            String token,
            Integer capacity
    ) {}

    public record EvaluationResponse(
            List<ActorToken> riders,
            List<ActorToken> restaurants,
            List<ActorToken> customers
    ) {}
}
