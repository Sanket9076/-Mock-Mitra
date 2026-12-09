package com.mockmitra.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

@Service
public class JwtService {

    private static final Set<String> DEFAULT_PLACEHOLDER_SECRETS = Set.of(
            "mock_mitra_dev_secret_key_change_in_production_32chars",
            "change_this_to_a_long_random_secret_key",
            "mock_mitra_change_this_secret_in_production_32chars"
    );

    private final SecretKey signingKey;
    private final long expirationMs;

    @Autowired
    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-ms:604800000}") long expirationMs,
            @Value("${app.env:dev}") String appEnv,
            Environment environment) {
        String activeProfiles = environment != null ? String.join(",", environment.getActiveProfiles()) : "";
        String renderFlag = environment != null ? environment.getProperty("RENDER", "") : "";
        validateSecretForEnvironment(secret, isProdEnvironment(appEnv, activeProfiles, renderFlag));
        this.signingKey = deriveHmacKey(secret);
        this.expirationMs = expirationMs;
    }

    public JwtService(String secret, long expirationMs) {
        this(secret, expirationMs, "dev", "");
    }

    public JwtService(String secret, long expirationMs, String appEnv, String activeProfiles) {
        validateSecretForEnvironment(secret, isProdEnvironment(appEnv, activeProfiles, ""));
        this.signingKey = deriveHmacKey(secret);
        this.expirationMs = expirationMs;
    }

    private static boolean isProdEnvironment(String appEnv, String activeProfiles, String renderFlag) {
        String env = appEnv != null ? appEnv.trim().toLowerCase(Locale.ROOT) : "";
        String profiles = activeProfiles != null ? activeProfiles.trim().toLowerCase(Locale.ROOT) : "";
        return "prod".equals(env)
                || "production".equals(env)
                || profiles.contains("prod")
                || "true".equalsIgnoreCase(renderFlag != null ? renderFlag.trim() : "");
    }

    private static void validateSecretForEnvironment(String secret, boolean isProd) {
        if (!isProd) {
            if (secret == null || secret.isBlank()) {
                throw new IllegalStateException("JWT_SECRET must not be blank");
            }
            return;
        }
        String normalized = secret != null ? secret.trim() : "";
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (normalized.length() < 32
                || DEFAULT_PLACEHOLDER_SECRETS.contains(normalized)
                || lower.contains("change_this")
                || lower.contains("dev_secret")) {
            throw new IllegalStateException(
                    "JWT_SECRET must be set to a strong non-default secret (>= 32 chars) in production");
        }
    }

    private SecretKey deriveHmacKey(String secret) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
            return Keys.hmacShaKeyFor(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }

    public String generateToken(String userId, String username, String email) {
        return generateToken(userId, username, email, "USER");
    }

    public String generateToken(String userId, String username, String email, String role) {
        String normalizedRole = (role == null || role.isBlank())
                ? "USER"
                : role.trim().replaceFirst("^ROLE_", "").toUpperCase(java.util.Locale.ROOT);
        Date now = new Date();
        Date expiry = new Date(now.getTime() + expirationMs);
        return Jwts.builder()
                .subject(email)
                .claim("id", userId)
                .claim("username", username)
                .claim("role", normalizedRole)
                .issuedAt(now)
                .expiration(expiry)
                .signWith(signingKey)
                .compact();
    }

    public Claims parseToken(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isValid(String token) {
        try {
            Claims claims = parseToken(token);
            return claims.getExpiration() != null && claims.getExpiration().after(new Date());
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }
}
