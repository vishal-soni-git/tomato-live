package com.tomato.live.order.controller;

import com.tomato.live.order.dto.CreateOrderRequest;
import com.tomato.live.order.dto.OrderResponse;
import com.tomato.live.order.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import com.tomato.live.order.dto.UpdateOrderStatusRequest;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ResponseEntity<?> createOrder(
            @RequestHeader(value = "Idempotency-Key", required = false)
            String idempotencyKey,

            @Valid @RequestBody CreateOrderRequest request,

            Authentication authentication
    ) {
        boolean isCustomer = authentication != null
                && authentication.getAuthorities()
                .stream()
                .anyMatch(authority ->
                {
                    String authorityAuthority = authority.getAuthority();
                    assert authorityAuthority != null;
                    return authorityAuthority.equals("ROLE_CUSTOMER");
                });

        if (!isCustomer) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body("Only customers can create orders.");
        }

        OrderService.OrderResult result = orderService.createOrder(
                authentication.getName(),
                idempotencyKey,
                request
        );

        return ResponseEntity
                .status(result.created()
                        ? HttpStatus.CREATED
                        : HttpStatus.OK)
                .body(result.order());
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<OrderResponse> getOrder(
            @PathVariable String orderId,
            Authentication authentication
    ) {
        if (authentication == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        return ResponseEntity.ok(
                orderService.getOrder(orderId, authentication.getName())
        );
    }

    @PostMapping("/{orderId}/status")
    public ResponseEntity<?> updateStatus(
            @PathVariable String orderId,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            Authentication authentication
    ) {
        if (authentication == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }

        OrderResponse response = orderService.updateOrderStatus(
                orderId,
                authentication.getName(),
                request.status()
        );

        return ResponseEntity.ok(response);
    }
}
