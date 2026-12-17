package com.clinic.security;

import java.io.IOException;
import java.util.Collections;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtService jwtService;

    private final SessionGuard sessionGuard;

    public JwtAuthenticationFilter(JwtService jwtService, SessionGuard sessionGuard) {
        this.jwtService = jwtService;
        this.sessionGuard = sessionGuard;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");

        if (authHeader != null && authHeader.startsWith("Bearer ")) {

            String token = authHeader.substring(7);

            try {
                Claims claims = jwtService.extractAllClaims(token);

                Long userId = claims.get("userId", Number.class).longValue();
                Long clinicId = claims.get("clinicId", Number.class).longValue();

                String mobile = claims.getSubject();
                String role = claims.get("role", String.class);
                Number version = claims.get("sessionVersion", Number.class);
                if (!sessionGuard.current(userId, clinicId, mobile, role,
                        version == null ? null : version.longValue())) {
                    throw new IllegalStateException("Session no longer valid");
                }

                AuthenticatedUser authenticatedUser =
                        new AuthenticatedUser(
                                userId,
                                clinicId,
                                mobile,
                                role
                        );

                UsernamePasswordAuthenticationToken authentication =
                        new UsernamePasswordAuthenticationToken(
                                authenticatedUser,
                                null,
                                Collections.singletonList(
                                        new SimpleGrantedAuthority("ROLE_" + role)
                                )
                        );

                SecurityContextHolder.getContext()
                        .setAuthentication(authentication);

            } catch (Exception e) {
                SecurityContextHolder.clearContext();
            }
        }

        filterChain.doFilter(request, response);
    }
}