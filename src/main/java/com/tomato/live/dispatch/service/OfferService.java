package com.tomato.live.dispatch.service;

import com.tomato.live.actor.entity.Actor;
import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.dispatch.dto.OfferResponse;
import com.tomato.live.dispatch.entity.Offer;
import com.tomato.live.dispatch.repository.OfferRepository;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class OfferService {

    private final OfferRepository offerRepository;
    private final ActorRepository actorRepository;
    private final LiveOrderRepository orderRepository;

    public OfferService(
            OfferRepository offerRepository,
            ActorRepository actorRepository,
            LiveOrderRepository orderRepository
    ) {
        this.offerRepository = offerRepository;
        this.actorRepository = actorRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional(readOnly = true)
    public List<OfferResponse> getPendingOffers(String riderId) {
        validateRider(riderId);

        return offerRepository.findByRiderIdAndStateAndExpiresAtAfter(
                        riderId, "PENDING", LocalDateTime.now()
                )
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public OfferResponse acceptOffer(String riderId, String offerId) {
        validateRider(riderId);

        Offer initialOffer = offerRepository.findById(offerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Offer not found."
                ));

        if (!initialOffer.getRiderId().equals(riderId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "This offer belongs to another rider."
            );
        }

        // Lock the order first so two riders cannot accept the same order.
        LiveOrder order = orderRepository.findByIdForUpdate(initialOffer.getOrderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found."
                ));

        Offer offer = offerRepository.findByIdForUpdate(offerId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Offer not found."
                ));

        LocalDateTime now = LocalDateTime.now();

        if (!offer.getRiderId().equals(riderId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "This offer belongs to another rider."
            );
        }

        if (!"PENDING".equals(offer.getState())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Offer is no longer pending."
            );
        }

        if (!offer.getExpiresAt().isAfter(now)) {
            // The retry scheduler will persist EXPIRED and dispatch the next rider.
            throw new ResponseStatusException(
                    HttpStatus.GONE, "Offer has expired."
            );
        }

        if (order.getStatus() != OrderStatus.READY || order.getRiderId() != null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Order is no longer available."
            );
        }

        // Use the same rider lock as dispatch before checking capacity.
        Actor rider = actorRepository.findByIdForUpdate(riderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Rider not found."
                ));

        if (!"RIDER".equalsIgnoreCase(rider.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only riders can accept offers."
            );
        }

        long activeOrders = orderRepository.countByRiderIdAndStatusIn(
                riderId,
                List.of(OrderStatus.READY, OrderStatus.PICKED_UP)
        );

        long pendingOffers = offerRepository.countByRiderIdAndStateAndExpiresAtAfter(
                riderId, "PENDING", now
        );

        if (rider.getCapacity() == null
                || activeOrders + pendingOffers > rider.getCapacity()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Rider capacity exceeded."
            );
        }

        order.setRiderId(riderId);
        orderRepository.save(order);

        offer.setState("ACCEPTED");
        offerRepository.save(offer);

        offerRepository.cancelOtherPendingOffers(order.getId(), offerId);

        return toResponse(offer);
    }

    private Actor validateRider(String riderId) {
        Actor rider = actorRepository.findById(riderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "Rider not found."
                ));

        if (!"RIDER".equalsIgnoreCase(rider.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Only riders can access offers."
            );
        }

        return rider;
    }

    private OfferResponse toResponse(Offer offer) {
        return new OfferResponse(
                offer.getId(),
                offer.getOrderId(),
                offer.getState(),
                offer.getExpiresAt()
        );
    }
}
