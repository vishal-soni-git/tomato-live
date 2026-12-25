package com.tomato.live.tracking.controller;

import com.tomato.live.tracking.service.TrackingService;

import jakarta.annotation.PreDestroy;

import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

@RestController
@RequestMapping("/api/orders")
public class TrackingController {

    private final TrackingService trackingService;

    private final ScheduledExecutorService scheduler =
            Executors.newScheduledThreadPool(4);

    public TrackingController(TrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @GetMapping(
            value = "/{orderId}/track",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE
    )
    public SseEmitter trackOrder(
            @PathVariable String orderId,
            Authentication authentication
    ) {
        if (authentication == null
                || authentication.getAuthorities().stream()
                .noneMatch(a -> "ROLE_CUSTOMER".equals(a.getAuthority()))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Customer access required"
            );
        }

        String customerId = authentication.getName();

        // Validate ownership before opening the stream.
        trackingService.getTrackingUpdate(orderId, customerId);

        SseEmitter emitter = new SseEmitter(0L);
        AtomicReference<ScheduledFuture<?>> scheduledTask =
                new AtomicReference<>();

        Runnable sendUpdate = () -> {
            try {
                TrackingService.TrackingUpdate update =
                        trackingService.getTrackingUpdate(orderId, customerId);

                emitter.send(
                        SseEmitter.event()
                                .name("tracking-update")
                                .data(update)
                );

                if ("DELIVERED".equals(update.status())
                        || "CANCELLED".equals(update.status())) {
                    emitter.complete();
                }

            } catch (IOException | RuntimeException exception) {
                emitter.completeWithError(exception);
            }
        };

        ScheduledFuture<?> task = scheduler.scheduleAtFixedRate(
                sendUpdate, 0, 5, TimeUnit.SECONDS
        );

        scheduledTask.set(task);

        Runnable stopTask = () -> {
            ScheduledFuture<?> current = scheduledTask.get();
            if (current != null) {
                current.cancel(false);
            }
        };

        emitter.onCompletion(stopTask);
        emitter.onTimeout(stopTask);
        emitter.onError(error -> stopTask.run());

        return emitter;
    }

    @PreDestroy
    public void shutdown() {
        scheduler.shutdown();
    }
}
