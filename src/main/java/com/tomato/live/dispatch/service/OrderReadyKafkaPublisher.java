package com.tomato.live.dispatch.service;

import com.tomato.live.dispatch.event.OrderReadyEvent;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class OrderReadyKafkaPublisher {

    private final KafkaTemplate<String, String> kafkaTemplate;

    public OrderReadyKafkaPublisher(
            KafkaTemplate<String, String> kafkaTemplate
    ) {
        this.kafkaTemplate = kafkaTemplate;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publishOrderReady(OrderReadyEvent event) {
        kafkaTemplate.send(
                "order-ready",
                event.orderId(),
                event.orderId()
        );
    }
}
