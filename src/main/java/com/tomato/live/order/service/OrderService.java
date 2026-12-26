package com.tomato.live.order.service;

import com.tomato.live.actor.repository.ActorRepository;
import com.tomato.live.dispatch.event.OrderReadyEvent;
import com.tomato.live.idempotency.entity.IdempotencyKey;
import com.tomato.live.idempotency.repository.IdempotencyKeyRepository;
import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.entity.OrderEvent;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.order.repository.LiveOrderRepository;
import com.tomato.live.order.repository.OrderEventRepository;
import org.springframework.context.ApplicationEventPublisher;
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
    private final OrderEventRepository orderEventRepository;
    private final ApplicationEventPublisher eventPublisher;

    public OrderService(
            LiveOrderRepository orderRepository,
            IdempotencyKeyRepository idempotencyRepository,
            ActorRepository actorRepository,
            OrderEventRepository orderEventRepository, ApplicationEventPublisher eventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.idempotencyRepository = idempotencyRepository;
        this.actorRepository = actorRepository;
        this.orderEventRepository = orderEventRepository;
        this.eventPublisher = eventPublisher;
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

        orderEventRepository.save(
                new OrderEvent(savedOrder.getId(), OrderStatus.PLACED.name())
        );

        return new OrderResult(toResponse(savedOrder), true);
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(String orderId, String actorId) {
        LiveOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found."
                ));

        var actor = actorRepository.findById(actorId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Actor not found."
                ));

        String role = actor.getRole().toUpperCase();

        boolean allowed = switch (role) {
            case "CUSTOMER" -> actorId.equals(order.getCustomerId());
            case "RESTAURANT" -> actorId.equals(order.getRestaurantId());
            case "RIDER" -> actorId.equals(order.getRiderId());
            default -> false;
        };

        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "You are not allowed to access this order."
            );
        }

        return toResponse(order);
    }

    @Transactional
    public OrderResponse updateOrderStatus(
            String orderId,
            String actorId,
            OrderStatus newStatus
    ) {
        LiveOrder order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found."
                ));

        var actor = actorRepository.findById(actorId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED,
                        "Actor not found."
                ));

        String role = actor.getRole().toUpperCase();
        OrderStatus currentStatus = order.getStatus();

        boolean allowed = switch (newStatus) {
            case ACCEPTED -> {
                if (!Boolean.TRUE.equals(order.getPaid())) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Order payment is pending."
                    );
                }

                yield role.equals("RESTAURANT")
                        && order.getRestaurantId().equals(actorId)
                        && currentStatus == OrderStatus.PLACED;
            }

            case READY -> role.equals("RESTAURANT")
                    && order.getRestaurantId().equals(actorId)
                    && currentStatus == OrderStatus.ACCEPTED;

            case PICKED_UP -> role.equals("RIDER")
                    && actorId.equals(order.getRiderId())
                    && currentStatus == OrderStatus.READY;

            case DELIVERED -> role.equals("RIDER")
                    && actorId.equals(order.getRiderId())
                    && currentStatus == OrderStatus.PICKED_UP;

            case CANCELLED -> role.equals("CUSTOMER")
                    && order.getCustomerId().equals(actorId)
                    && currentStatus == OrderStatus.PLACED;

            default -> false;
        };

        if (!allowed) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Invalid status transition or insufficient permission. Current status: "
                            + currentStatus + ", requested status: " + newStatus
            );
        }

        order.setStatus(newStatus);
        LiveOrder savedOrder = orderRepository.save(order);

        orderEventRepository.save(
                new OrderEvent(orderId, newStatus.name())
        );

        if (newStatus == OrderStatus.READY) {
            eventPublisher.publishEvent(new OrderReadyEvent(orderId));
        }

        return toResponse(savedOrder);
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
