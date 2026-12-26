package com.tomato.live.support.tool;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.entity.OrderEvent;
import com.tomato.live.order.repository.LiveOrderRepository;
import com.tomato.live.order.repository.OrderEventRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Component
public class OrderLookupTool {

    private final LiveOrderRepository orderRepository;
    private final OrderEventRepository eventRepository;

    public OrderLookupTool(
            LiveOrderRepository orderRepository,
            OrderEventRepository eventRepository
    ) {
        this.orderRepository = orderRepository;
        this.eventRepository = eventRepository;
    }

    public OrderData execute(String orderId, String customerId) {
        LiveOrder order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Order not found"
                ));

        if (!order.getCustomerId().equals(customerId)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot access this order"
            );
        }

        List<OrderEvent> timeline =
                eventRepository.findByOrderIdOrderByOccurredAtAsc(orderId);

        return new OrderData(order, timeline);
    }

    public record OrderData(
            LiveOrder order,
            List<OrderEvent> timeline
    ) {}
}
