package com.tomato.live.payment.service;

import com.tomato.live.order.entity.LiveOrder;
import com.tomato.live.order.repository.LiveOrderRepository;
import com.tomato.live.payment.dto.PaymentWebhookRequest;
import com.tomato.live.payment.entity.Payment;
import com.tomato.live.payment.repository.PaymentRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentWebhookService {

    private final PaymentRepository paymentRepository;
    private final LiveOrderRepository orderRepository;

    public PaymentWebhookService(
            PaymentRepository paymentRepository,
            LiveOrderRepository orderRepository
    ) {
        this.paymentRepository = paymentRepository;
        this.orderRepository = orderRepository;
    }

    @Transactional
    public boolean processPayment(PaymentWebhookRequest request) {

        if (request == null
                || request.eventId() == null
                || request.eventId().isBlank()
                || request.eventId().length() > 128
                || request.orderId() == null
                || request.orderId().isBlank()
                || request.orderId().length() > 64
                || request.amount() == null
                || request.amount().signum() <= 0
                || !"PAID".equalsIgnoreCase(request.status())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid payment webhook payload."
            );
        }

        LiveOrder order = orderRepository.findByIdForUpdate(request.orderId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Order not found."
                ));

        Payment existingEvent = paymentRepository.findById(request.eventId())
                .orElse(null);

        if (existingEvent != null) {

            if (!existingEvent.getOrderId().equals(request.orderId())
                    || existingEvent.getAmount().compareTo(request.amount()) != 0) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Webhook event ID was already used with different payment data."
                );
            }

            return false;
        }

        if (paymentRepository.findByOrderId(request.orderId()).isPresent()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Payment already exists for this order."
            );
        }

        if (Boolean.TRUE.equals(order.getPaid())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Order is already marked as paid."
            );
        }

        if (order.getTotal().compareTo(request.amount()) != 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Payment amount does not match order total."
            );
        }

        Payment payment = new Payment();
        payment.setEventId(request.eventId());
        payment.setOrderId(request.orderId());
        payment.setAmount(request.amount());

        paymentRepository.save(payment);

        order.setPaid(true);
        orderRepository.save(order);

        return true;
    }
}
