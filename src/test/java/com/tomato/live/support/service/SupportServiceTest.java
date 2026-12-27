package com.tomato.live.support.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.entity.OrderEvent;
import com.tomato.live.order.enums.OrderStatus;
import com.tomato.live.support.dto.SupportAnswer;
import com.tomato.live.support.tool.OrderLookupTool;
import com.tomato.live.support.tool.OrderTrackingTool;
import com.tomato.live.tracking.service.TrackingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SupportServiceTest {

    @Mock
    private OrderLookupTool orderLookupTool;

    @Mock
    private OrderTrackingTool orderTrackingTool;

    @InjectMocks
    private SupportService supportService;

    private LiveOrder order;

    @BeforeEach
    void setUp() {
        order = new LiveOrder();
        order.setId("order-123");
        order.setCustomerId("customer-123");
        order.setRestaurantId("restaurant-123");
        order.setStatus(OrderStatus.PLACED);
        order.setTotal(new BigDecimal("149.50"));
        order.setLat(27.1767);
        order.setLng(78.0081);
    }

    @Test
    void answersOrderTrackingUsingBothTools() {
        OrderEvent event = new OrderEvent("order-123", "PLACED");

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of(event)));

        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("PLACED", null, null, null));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Where is my order?"
        );

        assertEquals("ORDER_TRACKING", answer.intent());
        assertEquals("PLACED", answer.status());
        assertEquals("RESTAURANT_PREPARATION", answer.likelyDelayStage());
        assertEquals(1, answer.timeline().size());
        assertTrue(answer.answer().contains("A rider has not been assigned"));

        verify(orderLookupTool).execute("order-123", "customer-123");
        verify(orderTrackingTool).execute("order-123", "customer-123");
    }

    @Test
    void identifiesRiderAssignmentAsLikelyDelayStage() {
        order.setStatus(OrderStatus.READY);
        order.setRiderId(null);

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));

        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("READY", null, null, null));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Why is my order delayed?"
        );

        assertEquals("DELAY_QUERY", answer.intent());
        assertEquals("RIDER_ASSIGNMENT", answer.likelyDelayStage());
        assertTrue(answer.answer().contains("no rider is assigned"));
        assertNotNull(answer.clarification());
    }

    @Test
    void includesEtaWhenRiderIsOnTheWay() {
        order.setStatus(OrderStatus.PICKED_UP);
        order.setRiderId("rider-123");

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));

        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("PICKED_UP", "rider-123", 27.18, 8));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Why is delivery slow?"
        );

        assertEquals("DELIVERY_IN_PROGRESS", answer.likelyDelayStage());
        assertTrue(answer.answer().contains("8 minutes"));
        assertEquals(8, answer.tracking().etaMinutes());
    }

    @Test
    void recognizesNaturalLanguageDelayQuestions() {
        order.setStatus(OrderStatus.READY);
        order.setRiderId(null);

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));
        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("READY", null, null, null));

        for (String question : List.of(
                "Why has my order not arrived?",
                "It is taking too long",
                "My delivery is still waiting",
                "Why is my order stuck?"
        )) {
            SupportAnswer answer = supportService.answer(
                    "order-123", "customer-123", question
            );
            assertEquals("DELAY_QUERY", answer.intent(), question);
        }

        verify(orderLookupTool, times(4)).execute("order-123", "customer-123");
        verify(orderTrackingTool, times(4)).execute("order-123", "customer-123");
    }

    @Test
    void treatsOrdinaryWhereIsMyOrderQuestionAsTracking() {
        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));
        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("PLACED", null, null, null));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Where is my order?"
        );

        assertEquals("ORDER_TRACKING", answer.intent());
    }

    @Test
    void doesNotCallTrackingToolWhenOrderLookupRejectsCustomer() {
        when(orderLookupTool.execute("order-123", "other-customer"))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "You cannot access this order"
                ));

        assertThrows(ResponseStatusException.class, () ->
                supportService.answer(
                        "order-123", "other-customer", "Where is my order?"
                )
        );

        verify(orderTrackingTool, never()).execute(anyString(), anyString());
    }

    @Test
    void identifiesDeliveredOrderAsHavingNoActiveDelay() {
        order.setStatus(OrderStatus.DELIVERED);

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));

        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("DELIVERED", null, null, null));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Why is my order delayed?"
        );

        assertEquals("DELAY_QUERY", answer.intent());
        assertEquals("DELIVERED", answer.status());
        assertEquals("NO_ACTIVE_DELAY", answer.likelyDelayStage());
    }

    @Test
    void identifiesCancelledOrderSeparatelyFromDeliveryDelay() {
        order.setStatus(OrderStatus.CANCELLED);

        when(orderLookupTool.execute("order-123", "customer-123"))
                .thenReturn(new OrderLookupTool.OrderData(order, List.of()));

        when(orderTrackingTool.execute("order-123", "customer-123"))
                .thenReturn(tracking("CANCELLED", null, null, null));

        SupportAnswer answer = supportService.answer(
                "order-123", "customer-123", "Why is my order delayed?"
        );

        assertEquals("DELAY_QUERY", answer.intent());
        assertEquals("CANCELLED", answer.status());
        assertEquals("ORDER_CANCELLED", answer.likelyDelayStage());
    }

    private TrackingService.TrackingUpdate tracking(
            String status,
            String riderId,
            Double riderLat,
            Integer etaMinutes
    ) {
        return new TrackingService.TrackingUpdate(
                "order-123",
                status,
                riderId,
                riderLat,
                riderLat == null ? null : 78.0081,
                etaMinutes,
                null,
                null
        );
    }
}
