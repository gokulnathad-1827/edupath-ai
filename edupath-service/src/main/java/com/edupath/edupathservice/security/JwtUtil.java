package com.edupath.edupathservice.security;

import com.edupath.edupathservice.config.JwtProperties;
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

    public static final String TOKEN_TYPE_CLAIM = "token_type";
    public static final String ACCESS_TOKEN_TYPE = "access";
    public static final String REFRESH_TOKEN_TYPE = "refresh";

    private final JwtProperties jwtProperties;

    public JwtUtil(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
    }

    private SecretKey key() {
        String secret = jwtProperties.getSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalArgumentException("JWT secret is not configured");
        }
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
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

    public boolean isAllowedAccessTokenClaims(Claims claims) {
        if (claims == null) {
            return false;
        }
        Object rawTokenType = claims.get(TOKEN_TYPE_CLAIM);
        if (rawTokenType != null) {
            if (!(rawTokenType instanceof String tokenType)) {
                return false;
            }
            return ACCESS_TOKEN_TYPE.equals(tokenType);
        }
        // Transition compatibility for legacy access tokens issued before token_type existed:
        // legacy access tokens carry a nonblank string role claim, whereas refresh tokens never do.
        Object rawRole = claims.get("role");
        return rawRole instanceof String role && !role.isBlank();
    }

    public boolean isTokenValid(String token, String expectedEmail) {
        if (expectedEmail == null || expectedEmail.isBlank()) {
            return false;
        }
        final Claims claims = extractAllClaims(token);
        final String username = claims.getSubject();
        return expectedEmail.equals(username)
                && !isTokenExpired(claims)
                && isAllowedAccessTokenClaims(claims);
    }

    public boolean isTokenExpired(Claims claims) {
        Date expiration = claims == null ? null : claims.getExpiration();
        return expiration == null || expiration.before(new Date());
    }

    public boolean isTokenExpired(String token) {
        return isTokenExpired(extractAllClaims(token));
    }
}
