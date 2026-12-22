package com.edupath.edupathservice.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JwtAuthFilter.class);

    private static final Set<String> ALLOWED_ROLES = Set.of(
            "ADMIN",
            "TEACHER",
            "STUDENT",
            "PARENT",
            "COUNSELOR"
    );

    private final JwtUtil jwtUtil;

    public JwtAuthFilter(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        final String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            final String jwt = authHeader.substring(7);

            try {
                if (jwt.isBlank()) {
                    logger.warn("Blank JWT token rejected for [{}]", request.getRequestURI());
                    SecurityContextHolder.clearContext();
                } else {
                    final Claims claims = jwtUtil.extractAllClaims(jwt);
                    final String username = claims.getSubject();

                    if (username == null || username.isBlank()) {
                        logger.warn("JWT token with missing subject rejected for [{}]", request.getRequestURI());
                        SecurityContextHolder.clearContext();
                    } else if (jwtUtil.isTokenExpired(claims)) {
                        logger.warn("Expired or non-expiring JWT token rejected for [{}]", request.getRequestURI());
                        SecurityContextHolder.clearContext();
                    } else if (!jwtUtil.isAllowedAccessTokenClaims(claims)) {
                        logger.warn("JWT token with disallowed token type rejected for [{}]", request.getRequestURI());
                        SecurityContextHolder.clearContext();
                    } else {
                        String cleanRole = normalizeValidRole(claims.get("role"));
                        if (cleanRole == null) {
                            logger.warn("JWT token with missing or invalid role rejected for [{}]", request.getRequestURI());
                            SecurityContextHolder.clearContext();
                        } else if (SecurityContextHolder.getContext().getAuthentication() == null) {
                            UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                    username,
                                    null,
                                    List.of(new SimpleGrantedAuthority("ROLE_" + cleanRole))
                            );
                            authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                            SecurityContextHolder.getContext().setAuthentication(authToken);
                        }
                    }
                }
            } catch (ExpiredJwtException e) {
                logger.warn("Expired JWT token rejected for [{}]", request.getRequestURI());
                SecurityContextHolder.clearContext();
            } catch (JwtException | IllegalArgumentException e) {
                logger.warn("Invalid JWT token rejected for [{}] ({})", request.getRequestURI(), e.getClass().getSimpleName());
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }

    private String normalizeValidRole(Object rawRole) {
        if (!(rawRole instanceof String role)) {
            return null;
        }
        String cleanRole = role.trim().toUpperCase(Locale.ROOT);
        if (cleanRole.startsWith("ROLE_")) {
            cleanRole = cleanRole.substring(5).trim();
        }
        if (cleanRole.isEmpty() || !ALLOWED_ROLES.contains(cleanRole)) {
            return null;
        }
        return cleanRole;
    }
}
