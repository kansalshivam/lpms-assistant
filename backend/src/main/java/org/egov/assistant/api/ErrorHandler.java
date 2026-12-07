package org.egov.assistant.api;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Errors reach the panel as {@code {"error": "words it can show"}}. */
@RestControllerAdvice
public class ErrorHandler {

    private static final Logger log = LoggerFactory.getLogger(ErrorHandler.class);

    @ExceptionHandler
    public ResponseEntity<Map<String, String>> refused(ResponseStatusException e) {
        return error(e.getStatusCode(), String.valueOf(e.getReason()));
    }

    @ExceptionHandler
    public ResponseEntity<Map<String, String>> databaseAway(DataAccessException e) {
        log.warn("The database could not be used: {}", e.toString());
        return error(HttpStatusCode.valueOf(503), "The assistant isn't available just now. Please try again in a moment.");
    }

    private static ResponseEntity<Map<String, String>> error(HttpStatusCode status, String words) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_JSON).body(Map.of("error", words));
    }
}
