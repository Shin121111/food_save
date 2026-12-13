package com.goodstore;

import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

// Sends the reason of an expected error (for example "Deadline must be in the future") to the page.
// Other errors keep Spring's default answer, which never shows internal details such as SQL.
@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, Object>> statusError(ResponseStatusException error) {
        HttpStatusCode status = error.getStatusCode();
        String message = error.getReason() == null ? "" : error.getReason();
        return ResponseEntity.status(status).body(Map.of("status", status.value(), "message", message));
    }
}
