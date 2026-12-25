package com.tomato.live.dispatch.controller;

import com.tomato.live.dispatch.dto.OfferResponse;
import com.tomato.live.dispatch.service.OfferService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/riders")
public class OfferController {

    private final OfferService offerService;

    public OfferController(OfferService offerService) {
        this.offerService = offerService;
    }

    @GetMapping("/offers")
    public ResponseEntity<?> getOffers(Authentication authentication) {
        if (authentication == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        List<OfferResponse> offers =
                offerService.getPendingOffers(authentication.getName());

        return ResponseEntity.ok(offers);
    }

    @PostMapping("/{riderId}/offers/{offerId}/accept")
    public ResponseEntity<?> acceptOffer(
            @PathVariable String riderId,
            @PathVariable String offerId,
            Authentication authentication
    ) {
        if (authentication == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        if (!authentication.getName().equals(riderId)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("You can only accept offers assigned to your account.");
        }

        return ResponseEntity.ok(
                offerService.acceptOffer(riderId, offerId)
        );
    }
}
