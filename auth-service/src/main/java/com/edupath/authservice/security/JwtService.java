package com.edupath.authservice.security;

import com.edupath.authservice.config.JwtProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParserBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.UnsupportedJwtException;
import io.jsonwebtoken.security.Keys;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Service
public class JwtService {

    public static final String TOKEN_TYPE_CLAIM = "token_type";
    public static final String ACCESS_TOKEN_TYPE = "access";
    public static final String REFRESH_TOKEN_TYPE = "refresh";

    private final JwtProperties jwtProperties;

    public JwtService(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
    }

    public String generateAccessToken(UserDetails userDetails) {
        Map<String, Object> extraClaims = new HashMap<>();
        extraClaims.put(TOKEN_TYPE_CLAIM, ACCESS_TOKEN_TYPE);
        if (userDetails.getAuthorities() != null && !userDetails.getAuthorities().isEmpty()) {
            String role = userDetails.getAuthorities().iterator().next().getAuthority();
            extraClaims.put("role", role);
        }
        return buildToken(extraClaims, userDetails, jwtProperties.getAccessTokenExpiration(), null);
    }

    public String generateRefreshToken(UserDetails userDetails) {
        Map<String, Object> extraClaims = new HashMap<>();
        extraClaims.put(TOKEN_TYPE_CLAIM, REFRESH_TOKEN_TYPE);
        return buildToken(
                extraClaims,
                userDetails,
                jwtProperties.getRefreshTokenExpiration(),
                UUID.randomUUID().toString()
        );
    }

    public String extractUsername(String token) {
        return extractClaim(token, Claims::getSubject);
    }

    public String extractTokenType(String token) {
        return extractClaim(token, claims -> claims.get(TOKEN_TYPE_CLAIM, String.class));
    }

    public boolean isTokenValid(String token, UserDetails userDetails) {
        return isAccessTokenValid(token, userDetails);
    }

    public boolean isAccessTokenValid(String token, UserDetails userDetails) {
        final Claims claims = extractAllClaims(token);
        final String username = claims.getSubject();
        if (username == null || !username.equals(userDetails.getUsername()) || isTokenExpired(claims)) {
            return false;
        }
        return isAllowedAccessTokenClaims(claims);
    }

    public Claims parseAndValidateRefreshToken(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Refresh token is blank");
        }
        Claims claims = extractAllClaims(token);

        String subject = claims.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new JwtException("Missing subject claim");
        }
        if (isTokenExpired(claims)) {
            throw new JwtException("Refresh token expired");
        }
        String tokenType = claims.get(TOKEN_TYPE_CLAIM, String.class);
        if (!REFRESH_TOKEN_TYPE.equals(tokenType)) {
            throw new JwtException("Invalid token type");
        }
        String jti = claims.getId();
        if (jti == null || jti.isBlank()) {
            throw new JwtException("Missing refresh token identifier");
        }
        return claims;
    }

    public boolean isTokenExpired(Claims claims) {
        Date expiration = claims == null ? null : claims.getExpiration();
        return expiration == null || expiration.before(new Date());
    }

    public boolean isTokenExpired(String token) {
        return isTokenExpired(extractAllClaims(token));
    }

    public Claims extractAllClaims(String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("JWT token is blank");
        }
        JwtParserBuilder parserBuilder = Jwts.parser().verifyWith(getSigningKey());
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

    public <T> T extractClaim(String token, Function<Claims, T> resolver) {
        final Claims claims = extractAllClaims(token);
        return resolver.apply(claims);
    }

    private boolean isAllowedAccessTokenClaims(Claims claims) {
        String tokenType = claims.get(TOKEN_TYPE_CLAIM, String.class);
        if (ACCESS_TOKEN_TYPE.equals(tokenType)) {
            return true;
        }
        if (REFRESH_TOKEN_TYPE.equals(tokenType)) {
            return false;
        }
        if (tokenType != null) {
            return false;
        }
        // Transition compatibility for legacy access tokens issued before token_type existed:
        // legacy access tokens carry a nonblank string role claim, whereas refresh tokens never do.
        String role = claims.get("role", String.class);
        return role != null && !role.isBlank();
    }

    private String buildToken(Map<String, Object> extraClaims, UserDetails userDetails, long expiration, String jti) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder()
                .claims(extraClaims)
                .subject(userDetails.getUsername())
                .issuer(jwtProperties.getIssuer())
                .issuedAt(new Date(now))
                .expiration(new Date(now + expiration));
        if (jti != null && !jti.isBlank()) {
            builder.id(jti);
        }
        return builder.signWith(getSigningKey(), Jwts.SIG.HS256).compact();
    }

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(jwtProperties.getSecret().getBytes(StandardCharsets.UTF_8));
    }
}
