package com.edupath.authservice.security;

import com.edupath.authservice.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTokenTypeTest {

    private static final String TEST_SECRET = "test-only-auth-signing-key-at-least-32-bytes!";
    private static final String OTHER_SECRET = "other-only-auth-signing-key-at-least-32-bytes!";
    private static final String TEST_ISSUER = "EduPath-Auth-Service";

    private JwtService jwtService;
    private UserDetails studentUser;

    @BeforeEach
    void setUp() {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(TEST_SECRET);
        properties.setAccessTokenExpiration(3_600_000L);
        properties.setRefreshTokenExpiration(604_800_000L);
        properties.setIssuer(TEST_ISSUER);
        jwtService = new JwtService(properties);
        studentUser = new User(
                "student@example.test",
                "hashed-password",
                List.of(new SimpleGrantedAuthority("ROLE_STUDENT"))
        );
    }

    @Test
    void generatesDistinctAccessAndRefreshTokensWithExpectedClaims() {
        String accessToken = jwtService.generateAccessToken(studentUser);
        String refreshToken1 = jwtService.generateRefreshToken(studentUser);
        String refreshToken2 = jwtService.generateRefreshToken(studentUser);

        assertNotEquals(accessToken, refreshToken1);
        assertNotEquals(refreshToken1, refreshToken2);

        Claims accessClaims = jwtService.extractAllClaims(accessToken);
        assertEquals("access", accessClaims.get("token_type", String.class));
        assertEquals("ROLE_STUDENT", accessClaims.get("role", String.class));
        assertEquals("student@example.test", accessClaims.getSubject());
        assertEquals(TEST_ISSUER, accessClaims.getIssuer());
        assertNotNull(accessClaims.getIssuedAt());
        assertNotNull(accessClaims.getExpiration());

        Claims refreshClaims1 = jwtService.parseAndValidateRefreshToken(refreshToken1);
        Claims refreshClaims2 = jwtService.parseAndValidateRefreshToken(refreshToken2);
        assertEquals("refresh", refreshClaims1.get("token_type", String.class));
        assertNull(refreshClaims1.get("role"));
        assertEquals("student@example.test", refreshClaims1.getSubject());
        assertEquals(TEST_ISSUER, refreshClaims1.getIssuer());
        assertNotNull(refreshClaims1.getId());
        assertNotNull(refreshClaims2.getId());
        assertNotEquals(refreshClaims1.getId(), refreshClaims2.getId());
        assertTrue(refreshClaims1.getExpiration().after(accessClaims.getExpiration()));
    }

    @Test
    void refreshValidationRejectsAccessExpiredTamperedWrongIssuerWrongKeyAndMalformed() {
        String accessToken = jwtService.generateAccessToken(studentUser);
        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken(accessToken));

        String validRefresh = jwtService.generateRefreshToken(studentUser);
        String[] parts = validRefresh.split("\\.");
        String tamperedPayload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8)
                .replace("student@example.test", "admin@example.test");
        String tampered = parts[0] + "." + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(tamperedPayload.getBytes(StandardCharsets.UTF_8)) + "." + parts[2];
        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken(tampered));

        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String expiredRefresh = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "refresh")
                .id("jti-expired")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken(expiredRefresh));

        String wrongIssuerRefresh = Jwts.builder()
                .subject("student@example.test")
                .issuer("Other-Issuer")
                .claim("token_type", "refresh")
                .id("jti-wrong-iss")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken(wrongIssuerRefresh));

        SecretKey otherKey = Keys.hmacShaKeyFor(OTHER_SECRET.getBytes(StandardCharsets.UTF_8));
        String wrongSigRefresh = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "refresh")
                .id("jti-wrong-sig")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(otherKey, Jwts.SIG.HS256)
                .compact();
        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken(wrongSigRefresh));

        assertThrows(JwtException.class, () -> jwtService.parseAndValidateRefreshToken("malformed-jwt"));
        assertThrows(IllegalArgumentException.class, () -> jwtService.parseAndValidateRefreshToken("   "));
    }

    @Test
    void accessValidationRejectsRefreshTokensAndLegacyNoRoleTokensButAllowsLegacyAccessTokens() {
        String accessToken = jwtService.generateAccessToken(studentUser);
        String refreshToken = jwtService.generateRefreshToken(studentUser);

        assertTrue(jwtService.isTokenValid(accessToken, studentUser));
        assertFalse(jwtService.isTokenValid(refreshToken, studentUser));

        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String legacyAccessToken = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertTrue(jwtService.isTokenValid(legacyAccessToken, studentUser));

        String legacyRefreshLikeToken = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertFalse(jwtService.isTokenValid(legacyRefreshLikeToken, studentUser));

        String unknownTypeToken = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "unknown")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertFalse(jwtService.isTokenValid(unknownTypeToken, studentUser));

        String missingExpToken = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "access")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .signWith(key, Jwts.SIG.HS256)
                .compact();
        assertFalse(jwtService.isTokenValid(missingExpToken, studentUser));
    }

    @Test
    void enforcesIssuerAlgorithmAndRefreshJti() {
        String longSecret = "test-only-auth-signing-key-at-least-64-bytes-long-for-hs256-hs384!";
        JwtProperties properties = new JwtProperties();
        properties.setSecret(longSecret);
        properties.setAccessTokenExpiration(3_600_000L);
        properties.setRefreshTokenExpiration(604_800_000L);
        properties.setIssuer(TEST_ISSUER);
        JwtService strictJwtService = new JwtService(properties);
        SecretKey longKey = Keys.hmacShaKeyFor(longSecret.getBytes(StandardCharsets.UTF_8));

        String wrongIssuerAccess = Jwts.builder()
                .subject("student@example.test")
                .issuer("Wrong-Issuer")
                .claim("token_type", "access")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS256)
                .compact();
        assertThrows(JwtException.class, () -> strictJwtService.extractAllClaims(wrongIssuerAccess));

        String hs384Access = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "access")
                .claim("role", "ROLE_STUDENT")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS384)
                .compact();
        assertThrows(JwtException.class, () -> strictJwtService.extractAllClaims(hs384Access));

        String missingJtiRefresh = Jwts.builder()
                .subject("student@example.test")
                .issuer(TEST_ISSUER)
                .claim("token_type", "refresh")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(longKey, Jwts.SIG.HS256)
                .compact();
        assertThrows(JwtException.class, () -> strictJwtService.parseAndValidateRefreshToken(missingJtiRefresh));
    }
}
