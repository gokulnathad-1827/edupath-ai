package com.edupath.edupathservice.exception;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void handleGlobalException_sanitizesInternalDetails() {
        ResponseEntity<Map<String, Object>> res = handler.handleGlobalException(
                new RuntimeException("SQL syntax secret table passwords")
        );
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, res.getStatusCode());
        assertEquals("An unexpected error occurred.", res.getBody().get("message"));
        assertFalse(res.getBody().toString().contains("SQL syntax"));
    }

    @Test
    void handleBadRequestFormat_handlesMalformedJsonAndTypeMismatch() {
        HttpMessageNotReadableException malformed = new HttpMessageNotReadableException("bad json", (org.springframework.http.HttpInputMessage) null);
        ResponseEntity<Map<String, Object>> res1 = handler.handleBadRequestFormat(malformed);
        assertEquals(HttpStatus.BAD_REQUEST, res1.getStatusCode());
        assertEquals("Invalid request format", res1.getBody().get("message"));

        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "mongo-id", Long.class, "userId", (MethodParameter) null, new NumberFormatException("bad")
        );
        ResponseEntity<Map<String, Object>> res2 = handler.handleBadRequestFormat(mismatch);
        assertEquals(HttpStatus.BAD_REQUEST, res2.getStatusCode());
        assertEquals("Invalid request format", res2.getBody().get("message"));
    }

    @Test
    void handleAccessDenied_returnsGenericMessage_andInsufficientDataPreservesContract() {
        ResponseEntity<Map<String, Object>> denied = handler.handleAccessDeniedException(
                new AccessDeniedException("Sensitive Name Leak")
        );
        assertEquals(HttpStatus.FORBIDDEN, denied.getStatusCode());
        assertEquals("Access denied", denied.getBody().get("message"));

        ResponseEntity<Map<String, Object>> insufficient = handler.handleInsufficientDataException(
                new InsufficientDataException("Missing profile fields")
        );
        assertEquals(HttpStatus.BAD_REQUEST, insufficient.getStatusCode());
        assertEquals("INSUFFICIENT_STUDENT_DATA", insufficient.getBody().get("error"));
    }
}
