package com.tomato.live.order.service;

import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.idempotency.entity.IdempotencyKey;
import com.tomato.live.idempotency.repository.IdempotencyKeyRepository;
import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@Service
public class OrderService {

    private final LiveOrderRepository orderRepository;
    private final IdempotencyKeyRepository idempotencyRepository;
    private final ActorRepository actorRepository;

    public OrderService(
            LiveOrderRepository orderRepository,
            IdempotencyKeyRepository idempotencyRepository,
            ActorRepository actorRepository
    ) {
        this.orderRepository = orderRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.actorRepository = actorRepository;
    }

    @Transactional
    public OrderResult createOrder(
            String customerId,
            String idempotencyKey,
            CreateOrderRequest request
    ) {
        if (idempotencyKey == null || idempotencyKey.isBlank()
                || idempotencyKey.length() > 128) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid Idempotency-Key header is required."
            );
        }

        var restaurant = actorRepository.findById(request.restaurantId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Restaurant not found."
                ));

        if (!"RESTAURANT".equalsIgnoreCase(restaurant.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "The provided actor is not a restaurant."
            );
        }

        String orderId = UUID.randomUUID().toString();

        int reserved = idempotencyRepository.reserveKey(
                idempotencyKey,
                orderId
        );

        if (reserved == 0) {
            IdempotencyKey existingKey = idempotencyRepository
                    .findById(idempotencyKey)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Unable to resolve idempotency key."
                    ));

            LiveOrder existingOrder = orderRepository
                    .findById(existingKey.getOrderId())
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Existing order could not be found."
                    ));

            if (!existingOrder.getCustomerId().equals(customerId)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "This Idempotency-Key is already used by another customer."
                );
            }

            return new OrderResult(toResponse(existingOrder), false);
        }

        LiveOrder order = new LiveOrder();
        order.setId(orderId);
        order.setCustomerId(customerId);
        order.setRestaurantId(request.restaurantId());
        order.setStatus(OrderStatus.PLACED);
        order.setPaid(false);
        order.setTotal(request.total());
        order.setLat(request.lat());
        order.setLng(request.lng());

        LiveOrder savedOrder = orderRepository.save(order);

        return new OrderResult(toResponse(savedOrder), true);
    }

    private OrderResponse toResponse(LiveOrder order) {
        return new OrderResponse(
                order.getId(),
                order.getStatus().name(),
                order.getTotal()
        );
    }

    public record OrderResult(OrderResponse order, boolean created) {
    }
}
