package com.edupath.authservice.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CorsConfigTest {

    @Test
    void corsConfigurationSource_allowsExplicitOriginsWithCredentials() {
        CorsConfig corsConfig = new CorsConfig();
        ReflectionTestUtils.setField(corsConfig, "allowedOrigins", "http://localhost:5173, http://127.0.0.1:5173 , ");

        CorsConfigurationSource source = corsConfig.corsConfigurationSource();
        CorsConfiguration config = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/auth/login"));

        assertNotNull(config);
        assertEquals(List.of("http://localhost:5173", "http://127.0.0.1:5173"), config.getAllowedOrigins());
        assertNull(config.getAllowedOriginPatterns());
        assertEquals(Boolean.TRUE, config.getAllowCredentials());
    }

    @Test
    void corsConfigurationSource_rejectsWildcardWithCredentials() {
        CorsConfig corsConfig = new CorsConfig();
        ReflectionTestUtils.setField(corsConfig, "allowedOrigins", "http://localhost:5173, *");

        IllegalStateException ex = assertThrows(IllegalStateException.class, corsConfig::corsConfigurationSource);
        assertTrue(ex.getMessage().contains("Wildcard CORS origin"));
    }
}
