package com.nbagm.controller;

import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice(basePackages = "com.nbagm.controller")
public class ApiErrorHandler {
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> handleStatus(ResponseStatusException error) {
        String message = error.getReason();
        if (message == null) {
            message = error.getStatusCode().value() == 404
                    ? "요청한 항목을 찾을 수 없습니다." : "요청을 처리할 수 없습니다.";
        }
        return ResponseEntity.status(error.getStatusCode()).headers(error.getHeaders())
                .body(Map.of("message", message));
    }
}
