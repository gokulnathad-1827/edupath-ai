package com.edupath.careerservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CorsConfigTest {

    @Test
    void allowsConfiguredExplicitOriginsWithCredentialsAndAuthorizationHeader() {
        CorsConfig config = new CorsConfig();
        ReflectionTestUtils.setField(config, "allowedOrigins", " http://localhost:5173 , http://127.0.0.1:5173 ");

        CorsConfigurationSource source = config.corsConfigurationSource();
        CorsConfiguration cors = source.getCorsConfiguration(new MockHttpServletRequest("OPTIONS", "/api/careers"));

        assertNotNull(cors);
        assertEquals(List.of("http://localhost:5173", "http://127.0.0.1:5173"), cors.getAllowedOrigins());
        assertEquals(Boolean.TRUE, cors.getAllowCredentials());
        assertTrue(cors.getAllowedHeaders().contains("Authorization"));
        assertTrue(cors.getAllowedMethods().containsAll(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")));
    }

    @Test
    void rejectsWildcardOrigin() {
        CorsConfig config = new CorsConfig();
        ReflectionTestUtils.setField(config, "allowedOrigins", "*");

        assertThrows(IllegalStateException.class, config::corsConfigurationSource);
    }

    @Test
    void rejectsWildcardMixedWithExplicitOrigins() {
        CorsConfig config = new CorsConfig();
        ReflectionTestUtils.setField(config, "allowedOrigins", "http://localhost:5173, *");

        assertThrows(IllegalStateException.class, config::corsConfigurationSource);
    }

    @Test
    void rejectsSubdomainWildcardOrigin() {
        CorsConfig config = new CorsConfig();
        ReflectionTestUtils.setField(config, "allowedOrigins", "https://*.example.com");

        assertThrows(IllegalStateException.class, config::corsConfigurationSource);
    }
}
