package com.edupath.careerservice.security;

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

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(JwtAuthFilter.class);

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
                final Claims claims = jwtUtil.extractAllClaims(jwt);
                final String username = claims.getSubject();

                if (username == null || username.isBlank()) {
                    logger.warn("JWT token with missing subject rejected for [{}]", request.getRequestURI());
                    SecurityContextHolder.clearContext();
                } else if (jwtUtil.isTokenExpired(claims)) {
                    logger.warn("Expired or non-expiring JWT token rejected for [{}]", request.getRequestURI());
                    SecurityContextHolder.clearContext();
                } else if (SecurityContextHolder.getContext().getAuthentication() == null) {
                    String role = claims.get("role", String.class);
                    String cleanRole = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
                    if (cleanRole.startsWith("ROLE_")) {
                        cleanRole = cleanRole.substring(5).trim();
                    }

                    if (cleanRole.isEmpty()) {
                        logger.warn("JWT token with missing or blank role rejected for [{}]", request.getRequestURI());
                        SecurityContextHolder.clearContext();
                    } else {
                        UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                                username,
                                null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + cleanRole))
                        );
                        authToken.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                        SecurityContextHolder.getContext().setAuthentication(authToken);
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
}
