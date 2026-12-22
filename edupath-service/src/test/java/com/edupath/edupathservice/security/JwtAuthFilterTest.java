package com.edupath.edupathservice.security;

import com.edupath.edupathservice.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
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
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthFilterTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-64-bytes-long-for-hs256-hs384-hs512!";
    private static final String OTHER_SECRET = "different-signing-key-at-least-64-bytes-long-for-invalid-signature!";

    @Mock
    private HttpServletRequest request;
    @Mock
    private HttpServletResponse response;
    @Mock
    private FilterChain filterChain;

    private JwtUtil jwtUtil;
    private JwtAuthFilter jwtAuthFilter;
    private SecretKey signingKey;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        JwtProperties properties = new JwtProperties();
        properties.setSecret(TEST_SECRET);
        jwtUtil = spy(new JwtUtil(properties));
        jwtAuthFilter = new JwtAuthFilter(jwtUtil);
        signingKey = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void seedExistingAuthentication() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "stale@example.test",
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))
                )
        );
    }

    private String buildToken(
            SecretKey key,
            String subject,
            Object tokenType,
            Object role,
            Date expiration,
            io.jsonwebtoken.security.MacAlgorithm algorithm
    ) {
        var builder = Jwts.builder().issuedAt(new Date(System.currentTimeMillis() - 10_000));
        if (subject != null) {
            builder.subject(subject);
        }
        if (tokenType != null) {
            builder.claim(JwtUtil.TOKEN_TYPE_CLAIM, tokenType);
        }
        if (role != null) {
            builder.claim("role", role);
        }
        if (expiration != null) {
            builder.expiration(expiration);
        }
        return builder.signWith(key, algorithm).compact();
    }

    private Date futureExpiration() {
        return new Date(System.currentTimeMillis() + 60_000);
    }

    @Test
    void doFilterInternal_withoutAuthHeader_leavesContextNull() throws ServletException, IOException {
        when(request.getHeader("Authorization")).thenReturn(null);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtUtil, never()).extractAllClaims(anyString());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withBlankBearerToken_clearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        when(request.getHeader("Authorization")).thenReturn("Bearer    ");
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(jwtUtil, never()).extractAllClaims(anyString());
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
            "' role_admin ', ROLE_ADMIN"
    })
    void doFilterInternal_withValidAccessToken_assignsActualNormalizedRoleAndParsesOnce(
            String claimRole,
            String expectedAuthority
    ) throws ServletException, IOException {
        String token = buildToken(signingKey, "user@example.test", "access", claimRole, futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("user@example.test", auth.getName());
        List<String> roles = auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList();
        assertEquals(List.of(expectedAuthority), roles);
        verify(jwtUtil, times(1)).extractAllClaims(token);
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withLegacyAccessTokenWithoutTokenType_acceptsValidRole() throws ServletException, IOException {
        String token = buildToken(signingKey, "legacy@example.test", null, "ROLE_TEACHER", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("legacy@example.test", auth.getName());
        assertEquals(List.of("ROLE_TEACHER"), auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
        verify(jwtUtil, times(1)).extractAllClaims(token);
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withRefreshToken_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String refreshToken = Jwts.builder()
                .subject("user@example.test")
                .claim(JwtUtil.TOKEN_TYPE_CLAIM, "refresh")
                .id(UUID.randomUUID().toString())
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(futureExpiration())
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + refreshToken);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withRefreshTokenEvenIfRolePresent_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", "refresh", "ROLE_ADMIN", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "ACCESS", " access ", "service", ""})
    void doFilterInternal_withUnknownTokenType_isRejectedAndClearsContext(String tokenType) throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", tokenType, "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withNonStringTokenType_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", List.of("access"), "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withMissingRole_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", "access", null, futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "ROLE_", "ROLE_   ", "ROLE_USER", "USER", "SUPERADMIN"})
    void doFilterInternal_withBlankOrInvalidRole_isRejectedAndClearsContext(String role) throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", "access", role, futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withNonStringRole_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", "access", List.of("ROLE_ADMIN"), futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withLegacyTokenMissingRole_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", null, null, futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withMissingExpiration_isRejectedWithoutThrowing() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, "user@example.test", "access", "ROLE_STUDENT", null, Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        assertDoesNotThrow(() -> jwtAuthFilter.doFilterInternal(request, response, filterChain));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withExpiredToken_clearsContextWithoutSyntheticPrincipal() throws ServletException, IOException {
        seedExistingAuthentication();
        Date past = new Date(System.currentTimeMillis() - 60_000);
        String token = buildToken(signingKey, "user@example.test", "access", "ROLE_STUDENT", past, Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void doFilterInternal_withBlankSubject_isRejectedAndClearsContext(String subject) throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, subject, "access", "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withMissingSubject_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String token = buildToken(signingKey, null, "access", "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withTamperedPayload_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String valid = buildToken(signingKey, "user@example.test", "access", "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        String[] parts = valid.split("\\.");
        // Flip one character inside the payload segment while keeping the original signature
        char flipped = parts[1].charAt(0) == 'a' ? 'b' : 'a';
        String tampered = parts[0] + "." + flipped + parts[1].substring(1) + "." + parts[2];
        when(request.getHeader("Authorization")).thenReturn("Bearer " + tampered);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withInvalidSignature_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        SecretKey otherKey = Keys.hmacShaKeyFor(OTHER_SECRET.getBytes(StandardCharsets.UTF_8));
        String token = buildToken(otherKey, "user@example.test", "access", "ROLE_ADMIN", futureExpiration(), Jwts.SIG.HS256);
        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withMalformedToken_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        when(request.getHeader("Authorization")).thenReturn("Bearer not.a.valid-jwt");
        when(request.getRequestURI()).thenReturn("/api/students");

        jwtAuthFilter.doFilterInternal(request, response, filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(filterChain, times(1)).doFilter(request, response);
    }

    @Test
    void doFilterInternal_withNonHs256Algorithm_isRejectedAndClearsContext() throws ServletException, IOException {
        seedExistingAuthentication();
        String hs384Token = buildToken(signingKey, "user@example.test", "access", "ROLE_ADMIN", futureExpiration(), Jwts.SIG.HS384);
        String hs512Token = buildToken(signingKey, "user@example.test", "access", "ROLE_ADMIN", futureExpiration(), Jwts.SIG.HS512);

        when(request.getRequestURI()).thenReturn("/api/students");

        when(request.getHeader("Authorization")).thenReturn("Bearer " + hs384Token);
        jwtAuthFilter.doFilterInternal(request, response, filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        seedExistingAuthentication();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + hs512Token);
        jwtAuthFilter.doFilterInternal(request, response, filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        verify(filterChain, times(2)).doFilter(request, response);
    }

    @Test
    void jwtUtil_isTokenValid_checksSubjectExpirationAndTokenType() {
        String validAccess = buildToken(signingKey, "user@example.test", "access", "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        String validLegacy = buildToken(signingKey, "user@example.test", null, "ROLE_STUDENT", futureExpiration(), Jwts.SIG.HS256);
        String refresh = buildToken(signingKey, "user@example.test", "refresh", null, futureExpiration(), Jwts.SIG.HS256);
        String noExp = buildToken(signingKey, "user@example.test", "access", "ROLE_STUDENT", null, Jwts.SIG.HS256);

        assertTrue(jwtUtil.isTokenValid(validAccess, "user@example.test"));
        assertTrue(jwtUtil.isTokenValid(validLegacy, "user@example.test"));
        assertFalse(jwtUtil.isTokenValid(validAccess, "other@example.test"));
        assertFalse(jwtUtil.isTokenValid(validAccess, "   "));
        assertFalse(jwtUtil.isTokenValid(refresh, "user@example.test"));
        assertFalse(jwtUtil.isTokenValid(noExp, "user@example.test"));
    }

    @Test
    void doFilterInternal_whenIssuerConfigured_rejectsWrongIssuerAndAcceptsMatchingIssuer() throws ServletException, IOException {
        JwtProperties issuerProps = new JwtProperties();
        issuerProps.setSecret(TEST_SECRET);
        issuerProps.setIssuer("EduPath-Auth-Service");
        JwtAuthFilter issuerFilter = new JwtAuthFilter(new JwtUtil(issuerProps));

        String matchingIssuer = Jwts.builder()
                .subject("user@example.test")
                .issuer("EduPath-Auth-Service")
                .claim(JwtUtil.TOKEN_TYPE_CLAIM, "access")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(futureExpiration())
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + matchingIssuer);
        issuerFilter.doFilterInternal(request, response, filterChain);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());

        String wrongIssuer = Jwts.builder()
                .subject("user@example.test")
                .issuer("Untrusted-Issuer")
                .claim(JwtUtil.TOKEN_TYPE_CLAIM, "access")
                .claim("role", "ROLE_ADMIN")
                .issuedAt(new Date())
                .expiration(futureExpiration())
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
        when(request.getHeader("Authorization")).thenReturn("Bearer " + wrongIssuer);
        when(request.getRequestURI()).thenReturn("/api/students");
        issuerFilter.doFilterInternal(request, response, filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
