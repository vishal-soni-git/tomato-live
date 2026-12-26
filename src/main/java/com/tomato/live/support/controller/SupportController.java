package com.tomato.live.support.controller;

import com.tomato.live.support.dto.SupportAnswer;
import com.tomato.live.support.dto.SupportAskRequest;
import com.tomato.live.support.service.SupportService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/support")
public class SupportController {

    private final SupportService supportService;

    public SupportController(SupportService supportService) {
        this.supportService = supportService;
    }

    @PostMapping("/ask")
    public SupportAnswer ask(
            @Valid @RequestBody SupportAskRequest request,
            Authentication authentication
    ) {
        if (authentication == null
                || authentication.getAuthorities().stream()
                .noneMatch(authority ->
                        "ROLE_CUSTOMER".equals(authority.getAuthority()))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Customer access required"
            );
        }

        return supportService.answer(
                request.orderId(),
                authentication.getName(),
                request.question()
        );
    }
}
