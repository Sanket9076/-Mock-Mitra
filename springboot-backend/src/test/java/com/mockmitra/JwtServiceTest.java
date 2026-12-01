package com.mockmitra;

import com.mockmitra.security.JwtService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private final JwtService jwtService = new JwtService("test-secret-key-for-mock-mitra", 3600_000L);

    @Test
    void generatesAndValidatesTokenWithClaims() {
        String token = jwtService.generateToken("user-123", "Sanket", "sanket@example.com");

        assertTrue(jwtService.isValid(token));
        Claims claims = jwtService.parseToken(token);
        assertEquals("sanket@example.com", claims.getSubject());
        assertEquals("user-123", claims.get("id", String.class));
        assertEquals("Sanket", claims.get("username", String.class));
    }

    @Test
    void rejectsMalformedOrTamperedToken() {
        String token = jwtService.generateToken("user-123", "Sanket", "sanket@example.com");
        assertFalse(jwtService.isValid(token + "tampered"));
        assertFalse(jwtService.isValid("not.a.jwt"));
    }
}
