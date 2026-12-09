package com.mockmitra.security;

import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

/**
 * Resolves and validates the authenticated user principal for protected endpoints.
 */
public final class SecurityUtils {

    private SecurityUtils() {}

    public static String requireAuthenticatedUsername(Authentication authentication) {
        if (authentication == null
                || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authentication required");
        }
        String name = authentication.getName();
        if (name == null
                || name.isBlank()
                || "anonymousUser".equalsIgnoreCase(name.trim())
                || "Anonymous".equalsIgnoreCase(name.trim())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Valid authenticated user required");
        }
        return name.trim();
    }

    public static String requireMatchingUsername(Authentication authentication, String targetUsername) {
        String principal = requireAuthenticatedUsername(authentication);
        if (targetUsername == null || targetUsername.isBlank() || !principal.equals(targetUsername.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Access denied for requested user");
        }
        return principal;
    }
}
