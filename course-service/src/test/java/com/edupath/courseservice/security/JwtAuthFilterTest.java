package com.edupath.courseservice.security;

import com.edupath.courseservice.config.JwtProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class JwtAuthFilterTest {

    private static final String TEST_SECRET = "test-only-signing-key-at-least-32-bytes-long!";
    private static final String OTHER_SECRET = "different-signing-key-at-least-32-bytes-long!";

    private JwtAuthFilter filter;
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(TEST_SECRET);
        filter = new JwtAuthFilter(new JwtUtil(properties));
        filterChain = mock(FilterChain.class);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void validAdminTokenSetsSingleAdminAuthority() throws Exception {
        String token = buildToken(TEST_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        MockHttpServletRequest req = requestWithBearer(token);
        MockHttpServletResponse res = new MockHttpServletResponse();

        filter.doFilter(req, res, filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("admin@example.test", auth.getName());
        assertEquals(1, auth.getAuthorities().size());
        assertEquals("ROLE_ADMIN", auth.getAuthorities().iterator().next().getAuthority());
        verify(filterChain).doFilter(req, res);
    }

    @Test
    void validStudentTokenSetsSingleStudentAuthority() throws Exception {
        String token = buildToken(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals(1, auth.getAuthorities().size());
        assertEquals("ROLE_STUDENT", auth.getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void validTeacherTokenSetsSingleTeacherAuthority() throws Exception {
        String token = buildToken(TEST_SECRET, "teacher@example.test", "ROLE_TEACHER", 60_000);

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals(1, auth.getAuthorities().size());
        assertEquals("ROLE_TEACHER", auth.getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void validUnprefixedLowercaseRoleIsNormalized() throws Exception {
        String token = buildToken(TEST_SECRET, "student@example.test", "student", 60_000);

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals(1, auth.getAuthorities().size());
        assertEquals("ROLE_STUDENT", auth.getAuthorities().iterator().next().getAuthority());
    }

    @Test
    void missingRoleClaimLeavesContextEmpty() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String refreshLikeToken = Jwts.builder()
                .subject("student@example.test")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        filter.doFilter(requestWithBearer(refreshLikeToken), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void blankRoleAndBarePrefixLeaveContextEmpty() throws Exception {
        String blankRole = buildToken(TEST_SECRET, "user@example.test", "   ", 60_000);
        filter.doFilter(requestWithBearer(blankRole), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        String barePrefix = buildToken(TEST_SECRET, "user@example.test", "ROLE_  ", 60_000);
        filter.doFilter(requestWithBearer(barePrefix), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void missingExpirationClaimLeavesContextEmpty() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String noExpToken = Jwts.builder()
                .subject("student@example.test")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        filter.doFilter(requestWithBearer(noExpToken), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void missingAuthorizationHeaderLeavesContextEmpty() throws Exception {
        filter.doFilter(new MockHttpServletRequest(), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void nonBearerHeaderLeavesContextEmpty() throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Basic dXNlcjpwYXNz");

        filter.doFilter(req, new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void expiredTokenLeavesContextEmpty() throws Exception {
        String token = buildToken(TEST_SECRET, "student@example.test", "ROLE_STUDENT", -60_000);

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void invalidSignatureAndTamperedPayloadLeaveContextEmpty() throws Exception {
        String wrongKey = buildToken(OTHER_SECRET, "admin@example.test", "ROLE_ADMIN", 60_000);
        filter.doFilter(requestWithBearer(wrongKey), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        String validStudent = buildToken(TEST_SECRET, "student@example.test", "ROLE_STUDENT", 60_000);
        String[] parts = validStudent.split("\\.");
        String tamperedPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("ROLE_STUDENT", "ROLE_ADMIN");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(tamperedPayload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];

        filter.doFilter(requestWithBearer(tampered), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void malformedTokenLeavesContextEmpty() throws Exception {
        filter.doFilter(requestWithBearer("not-a-valid-jwt"), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void nonStringRoleClaimLeavesContextEmpty() throws Exception {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String token = Jwts.builder()
                .subject("admin@example.test")
                .claim("role", List.of("ROLE_ADMIN"))
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void blankSubjectLeavesContextEmpty() throws Exception {
        String token = buildToken(TEST_SECRET, "  ", "ROLE_ADMIN", 60_000);

        filter.doFilter(requestWithBearer(token), new MockHttpServletResponse(), filterChain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    private MockHttpServletRequest requestWithBearer(String token) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.addHeader("Authorization", "Bearer " + token);
        return req;
    }

    @Test
    void enforcesConfiguredIssuerAndPinsHs256() throws Exception {
        String longSecret = "test-only-course-secret-at-least-64-bytes-long-for-hs256-hs384!!";
        JwtProperties props = new JwtProperties();
        props.setSecret(longSecret);
        props.setIssuer("EduPath-Auth-Service");
        JwtAuthFilter strictFilter = new JwtAuthFilter(new JwtUtil(props));
        SecretKey longKey = Keys.hmacShaKeyFor(longSecret.getBytes(StandardCharsets.UTF_8));

        String wrongIssuer = Jwts.builder()
                .subject("student@example.test")
                .issuer("Other-Issuer")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS256)
                .compact();
        strictFilter.doFilter(requestWithBearer(wrongIssuer), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        String hs384Token = Jwts.builder()
                .subject("student@example.test")
                .issuer("EduPath-Auth-Service")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS384)
                .compact();
        strictFilter.doFilter(requestWithBearer(hs384Token), new MockHttpServletResponse(), filterChain);
        assertNull(SecurityContextHolder.getContext().getAuthentication());

        String valid = Jwts.builder()
                .subject("student@example.test")
                .issuer("EduPath-Auth-Service")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS256)
                .compact();
        strictFilter.doFilter(requestWithBearer(valid), new MockHttpServletResponse(), filterChain);
        assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    }

    private String buildToken(String secret, String subject, String role, long offsetMillis) {
        SecretKey key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(subject)
                .claim("role", role)
                .issuedAt(new Date(System.currentTimeMillis() - 10_000))
                .expiration(new Date(System.currentTimeMillis() + offsetMillis))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }
}
