package com.clinic.security;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import io.jsonwebtoken.Claims;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SessionGuardTest {
    @Test void missingOrInvalidVersionNeverQueriesDatabase(){
        var jdbc=mock(JdbcTemplate.class);
        var guard=new SessionGuard(jdbc);
        assertFalse(guard.current(1L,2L,"0000000000","OWNER",null));
        assertFalse(guard.current(1L,2L,"0000000000","OWNER",-1L));
        assertFalse(guard.current(1L,2L,"0000000000","UNKNOWN",0L));
        verifyNoInteractions(jdbc);
    }
    @Test void persistedAccountMustMatch(){
        var jdbc=mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(),eq(Boolean.class),eq(1L),eq(2L),eq("0000000000"),eq("OWNER"),eq(0L)))
            .thenReturn(true,false);
        var guard=new SessionGuard(jdbc);
        assertTrue(guard.current(1L,2L,"0000000000","OWNER",0L));
        assertFalse(guard.current(1L,2L,"0000000000","OWNER",0L));
    }
    @Test void jwtVersionRoundTrip() throws Exception {
        var service=new JwtService();
        var secret=JwtService.class.getDeclaredField("secret");secret.setAccessible(true);
        secret.set(service,java.util.Base64.getEncoder().encodeToString(new byte[64]));
        var expiration=JwtService.class.getDeclaredField("expiration");expiration.setAccessible(true);expiration.set(service,60000L);
        var claims=service.extractAllClaims(service.generateToken("0000000000",1L,2L,"OWNER",7L));
        assertEquals(7L,claims.get("sessionVersion",Number.class).longValue());
        assertEquals("OWNER",claims.get("role",String.class));
    }
    @Test void filterRejectsRevokedAndLegacyTokens() throws Exception {
        var jwt=mock(JwtService.class);var guard=mock(SessionGuard.class);var claims=mock(Claims.class);
        var filter=new JwtAuthenticationFilter(jwt,guard);
        var request=mock(HttpServletRequest.class);var response=mock(HttpServletResponse.class);var chain=mock(FilterChain.class);
        when(request.getHeader("Authorization")).thenReturn("Bearer test");
        when(jwt.extractAllClaims("test")).thenReturn(claims);
        when(claims.get("userId",Number.class)).thenReturn(1L);
        when(claims.get("clinicId",Number.class)).thenReturn(2L);
        when(claims.getSubject()).thenReturn("0000000000");
        when(claims.get("role",String.class)).thenReturn("OWNER");
        when(claims.get("sessionVersion",Number.class)).thenReturn(7L,7L,null);
        when(guard.current(1L,2L,"0000000000","OWNER",7L)).thenReturn(true,false);
        try {
            filter.doFilterInternal(request,response,chain);
            assertNotNull(SecurityContextHolder.getContext().getAuthentication());
            filter.doFilterInternal(request,response,chain);
            assertNull(SecurityContextHolder.getContext().getAuthentication());
            filter.doFilterInternal(request,response,chain);
            assertNull(SecurityContextHolder.getContext().getAuthentication());
        } finally {SecurityContextHolder.clearContext();}
    }
}
