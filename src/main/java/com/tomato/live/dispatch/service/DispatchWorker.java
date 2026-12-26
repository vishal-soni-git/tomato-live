package com.tomato.live.dispatch.service;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class DispatchWorker {

    private final DispatchService dispatchService;

    public DispatchWorker(DispatchService dispatchService) {
        this.dispatchService = dispatchService;
    }

    @KafkaListener(topics = "order-ready", groupId = "tomato-dispatch-v1")
    public void dispatchOrder(String orderId) {
        dispatchService.dispatchNext(orderId);
    }
}
