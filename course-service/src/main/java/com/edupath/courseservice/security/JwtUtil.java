package com.edupath.courseservice.security;

import com.edupath.courseservice.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.function.Function;

@Component
public class JwtUtil {

    private final JwtProperties jwtProperties;

    public JwtUtil(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
    }

    private SecretKey key() {
        return Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public String extractRole(String token) {
        return extractClaim(token, claims -> claims.get("role", String.class));
    }

    public <T> T extractClaim(String token, Function<Claims, T> claimsResolver) {
        final Claims claims = extractAllClaims(token);
        return claimsResolver.apply(claims);
    }

    public Claims extractAllClaims(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("JWT token is blank");
        }
        JwtParserBuilder parserBuilder = Jwts.parser().verifyWith(key());
        String issuer = jwtProperties.getIssuer();
        if (issuer != null && !issuer.isBlank()) {
            parserBuilder.requireIssuer(issuer.trim());
        }
        Jws<Claims> jws = parserBuilder.build().parseSignedClaims(token);
        String algorithm = jws.getHeader() == null ? null : jws.getHeader().getAlgorithm();
        if (!Jwts.SIG.HS256.getId().equals(algorithm)) {
            throw new UnsupportedJwtException("Unsupported JWT signing algorithm");
        }
        return jws.getPayload();
    }

    public boolean isTokenExpired(Claims claims) {
        Date expiration = claims == null ? null : claims.getExpiration();
        return expiration == null || expiration.before(new Date());
    }

    public boolean isTokenExpired(String token) {
        return isTokenExpired(extractAllClaims(token));
    }
}
