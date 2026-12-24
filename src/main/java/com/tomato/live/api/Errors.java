package com.tomato.live.api;

import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestControllerAdvice
public class Errors {
	private static final Logger log = LoggerFactory.getLogger(Errors.class);

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<?> status(ResponseStatusException e) {
		log.debug("Request rejected with status {}: {}", e.getStatusCode(), e.getReason());
		return ResponseEntity.status(e.getStatusCode()).body(Map.of("error", e.getStatusCode().toString(), "message",
				Objects.toString(e.getReason(), "Request failed")));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<?> validation(MethodArgumentNotValidException e) {
		log.debug("Request validation failed for {} field(s)", e.getBindingResult().getFieldErrorCount());
		return ResponseEntity.badRequest()
				.body(Map.of("error", "VALIDATION_ERROR", "message", "Request validation failed", "details",
						e.getBindingResult().getFieldErrors().stream()
								.map(x -> x.getField() + ": " + x.getDefaultMessage()).toList()));
	}

	@ExceptionHandler(Exception.class)
	ResponseEntity<?> unexpected(Exception e) {
		log.error("Unhandled request failure", e);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
				.body(Map.of("error", "INTERNAL_ERROR", "message", "An unexpected error occurred"));
	}
}
