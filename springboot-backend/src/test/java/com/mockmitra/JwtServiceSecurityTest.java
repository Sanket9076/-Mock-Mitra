package com.mockmitra;

import com.mockmitra.security.JwtService;
import io.jsonwebtoken.Claims;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceSecurityTest {

    @Test
    void generatesValidTokenAndExtractsClaims() {
        JwtService jwtService = new JwtService("test_secret_key_that_is_sufficiently_long_for_hmac", 60_000L);
        String token = jwtService.generateToken("user-42", "Sanket", "sanket@example.com");

        assertTrue(jwtService.isValid(token));
        Claims claims = jwtService.parseToken(token);
        assertEquals("sanket@example.com", claims.getSubject());
        assertEquals("user-42", claims.get("id", String.class));
        assertEquals("Sanket", claims.get("username", String.class));
        assertEquals("USER", claims.get("role", String.class));

        String adminToken = jwtService.generateToken("admin-1", "AdminUser", "admin@example.com", "ADMIN");
        assertEquals("ADMIN", jwtService.parseToken(adminToken).get("role", String.class));
    }

    @Test
    void rejectsDefaultOrShortJwtSecretInProduction() {
        assertThrows(IllegalStateException.class, () ->
                new JwtService("mock_mitra_dev_secret_key_change_in_production_32chars", 60_000L, "prod", ""));
        assertThrows(IllegalStateException.class, () ->
                new JwtService("change_this_to_a_long_random_secret_key", 60_000L, "dev", "prod"));
        assertThrows(IllegalStateException.class, () ->
                new JwtService("short-secret", 60_000L, "production", ""));

        assertDoesNotThrow(() ->
                new JwtService("0123456789abcdef0123456789abcdef_strong_prod_secret", 60_000L, "prod", "prod"));
    }

    @Test
    void rejectsTamperedOrExpiredTokens() {
        JwtService jwtService = new JwtService("test_secret_key_that_is_sufficiently_long_for_hmac", 60_000L);
        String token = jwtService.generateToken("user-42", "Sanket", "sanket@example.com");

        assertFalse(jwtService.isValid(token + "tampered"));
        assertFalse(jwtService.isValid("not.a.jwt"));

        JwtService expiredJwtService = new JwtService("test_secret_key_that_is_sufficiently_long_for_hmac", -5_000L);
        String expiredToken = expiredJwtService.generateToken("user-42", "Sanket", "sanket@example.com");
        assertFalse(jwtService.isValid(expiredToken));
    }
}
