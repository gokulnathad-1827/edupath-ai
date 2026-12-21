package com.edupath.edupathservice.security;

import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthFilterTest {

    @Mock
    private JwtUtil jwtUtil;
    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;
    @Mock
    private FilterChain filterChain;

    private JwtAuthFilter jwtAuthFilter;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        jwtAuthFilter = new JwtAuthFilter(jwtUtil);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void doFilterInternal_withoutAuthHeader_leavesContextNull() throws ServletException, IOException {
        when(request.getHeader("Authorization")).thenReturn(null);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withExpiredToken_clearsContextWithoutSyntheticPrincipal() throws ServletException, IOException {
        when(request.getHeader("Authorization")).thenReturn("Bearer expired.jwt.token");
        when(request.getRequestURI()).thenReturn("/api/students");
        when(jwtUtil.extractUsername("expired.jwt.token")).thenThrow(new ExpiredJwtException(null, null, "expired"));

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withInvalidToken_clearsContextWithoutSyntheticPrincipal() throws ServletException, IOException {
        when(request.getHeader("Authorization")).thenReturn("Bearer bad.jwt.token");
        when(request.getRequestURI()).thenReturn("/api/students");
        when(jwtUtil.extractUsername("bad.jwt.token")).thenThrow(new JwtException("invalid"));

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @ParameterizedTest
    @CsvSource({
            "ROLE_STUDENT, ROLE_STUDENT",
            "student, ROLE_STUDENT",
            "ROLE_TEACHER, ROLE_TEACHER",
            "ROLE_PARENT, ROLE_PARENT",
            "ROLE_COUNSELOR, ROLE_COUNSELOR",
            "ROLE_ADMIN, ROLE_ADMIN",
            "'', ROLE_USER"
    })
    void doFilterInternal_withValidToken_assignsOnlyActualNormalizedRole(String claimRole, String expectedAuthority) throws ServletException, IOException {
        String token = "valid.jwt.token";
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(jwtUtil.extractUsername(token)).thenReturn("user@example.com");
        when(jwtUtil.isTokenExpired(token)).thenReturn(false);
        when(jwtUtil.extractRole(token)).thenReturn(claimRole);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("user@example.com", auth.getName());
        List<String> roles = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        assertEquals(List.of(expectedAuthority), roles);
        verify(filterChain, times(1)).doFilter(request, response);
    }
}
