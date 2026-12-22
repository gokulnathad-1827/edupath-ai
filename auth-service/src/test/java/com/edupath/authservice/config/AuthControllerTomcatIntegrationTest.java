package com.edupath.authservice.config;

import com.edupath.authservice.controller.AuthController;
import com.edupath.authservice.exception.GlobalExceptionHandler;
import com.edupath.authservice.security.CustomUserDetailsService;
import com.edupath.authservice.security.JwtAuthenticationFilter;
import com.edupath.authservice.security.JwtService;
import com.edupath.authservice.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoDataAutoConfiguration;
import org.springframework.boot.autoconfigure.data.mongo.MongoRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.mongo.MongoAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(
        classes = AuthControllerTomcatIntegrationTest.TestTomcatApp.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "cors.origins=http://localhost:5173",
                "management.health.mail.enabled=false"
        }
)
class AuthControllerTomcatIntegrationTest {

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            MongoAutoConfiguration.class,
            MongoDataAutoConfiguration.class,
            MongoRepositoriesAutoConfiguration.class
    })
    @Import({
            SecurityConfig.class,
            CorsConfig.class,
            JwtAuthenticationFilter.class,
            AuthController.class,
            GlobalExceptionHandler.class
    })
    static class TestTomcatApp {
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private JwtService jwtService;

    @MockitoBean
    private CustomUserDetailsService userDetailsService;

    @Test
    void emptyAndMissingRefreshTokenReturn400OverRealTomcat() {
        for (String payload : new String[]{"{\"refreshToken\":\"\"}", "{\"refreshToken\":\"   \"}", "{}"}) {
            ResponseEntity<Map> res = postJson("/auth/refresh-token", payload);
            assertEquals(HttpStatus.BAD_REQUEST, res.getStatusCode(), "Payload: " + payload);
            assertNotNull(res.getBody());
            assertEquals(400, res.getBody().get("status"));
            assertEquals("Bad Request", res.getBody().get("error"));
            assertNotNull(res.getBody().get("fieldErrors"));
        }
    }

    @Test
    void malformedJsonReturns400OverRealTomcat() {
        ResponseEntity<Map> res = postJson("/auth/refresh-token", "{broken-json");
        assertEquals(HttpStatus.BAD_REQUEST, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals(400, res.getBody().get("status"));
        assertEquals("Invalid request format", res.getBody().get("message"));
    }

    @Test
    void invalidRefreshTokenReturns401OverRealTomcat() {
        when(authService.refreshToken("expired-or-tampered"))
                .thenThrow(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid or expired refresh token"));

        ResponseEntity<Map> res = postJson("/auth/refresh-token", "{\"refreshToken\":\"expired-or-tampered\"}");
        assertEquals(HttpStatus.UNAUTHORIZED, res.getStatusCode());
        assertNotNull(res.getBody());
        assertEquals(401, res.getBody().get("status"));
        assertEquals("Invalid or expired refresh token", res.getBody().get("message"));
    }

    @Test
    void unexpectedErrorReturnsGeneric500OverRealTomcat() {
        when(authService.refreshToken("boom"))
                .thenThrow(new RuntimeException("secret-internal-message-xyz"));

        ResponseEntity<String> res = restTemplate.postForEntity(
                "/auth/refresh-token",
                jsonEntity("{\"refreshToken\":\"boom\"}"),
                String.class
        );
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, res.getStatusCode());
        assertNotNull(res.getBody());
        assertTrue(res.getBody().contains("An unexpected error occurred"));
        assertFalse(res.getBody().contains("secret-internal-message-xyz"));
    }

    private ResponseEntity<Map> postJson(String path, String jsonBody) {
        return restTemplate.postForEntity(path, jsonEntity(jsonBody), Map.class);
    }

    private HttpEntity<String> jsonEntity(String jsonBody) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(jsonBody, headers);
    }
}
