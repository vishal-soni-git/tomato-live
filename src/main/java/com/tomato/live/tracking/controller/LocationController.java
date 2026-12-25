package com.tomato.live.tracking.controller;

import com.tomato.live.tracking.dto.LocationRequest;
import com.tomato.live.tracking.service.LocationService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/riders")
public class LocationController {

    private final LocationService locationService;

    public LocationController(LocationService locationService) {
        this.locationService = locationService;
    }

    @PostMapping("/{riderId}/location")
    @ResponseStatus(HttpStatus.OK)
    public LocationResponse updateLocation(
            @PathVariable String riderId,
            @Valid @RequestBody LocationRequest request,
            Authentication authentication
    ) {
        if (authentication == null
                || !authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_RIDER"))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Rider access required"
            );
        }

        if (!riderId.equals(authentication.getName())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You can only update your own location"
            );
        }

        locationService.updateLocation(riderId, request);

        return new LocationResponse(
                true,
                riderId,
                request.lat(),
                request.lng()
        );
    }

    public record LocationResponse(
            boolean success,
            String riderId,
            Double lat,
            Double lng
    ) {}
}
