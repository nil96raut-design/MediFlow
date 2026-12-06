package com.mediflow.common.security;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.common.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    private static final int MIN_SECRET_BYTES = 32;

    private final SecretKey secretKey;
    private final long expirationSeconds;
    private final Clock clock;

    public JwtService(AppProperties appProperties, Clock clock, Environment environment) {
        String rawSecret = appProperties.security() != null ? appProperties.security().jwtSecret() : null;
        byte[] keyBytes;
        if (rawSecret != null && !rawSecret.isBlank()) {
            keyBytes = rawSecret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException("JWT_SECRET must be at least 32 bytes (256 bits).");
            }
        } else if (environment != null && environment.acceptsProfiles(Profiles.of("embedded", "test"))) {
            // Ephemeral per-JVM key for local zero-config embedded/test runs without committed secrets
            keyBytes = new byte[MIN_SECRET_BYTES];
            new SecureRandom().nextBytes(keyBytes);
        } else {
            throw new IllegalStateException("JWT_SECRET environment variable must be configured.");
        }

        this.secretKey = Keys.hmacShaKeyFor(keyBytes);
        this.expirationSeconds = appProperties.security().jwtExpirationSeconds();
        this.clock = clock;
    }

    public String generateToken(User user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(expirationSeconds);
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("email", user.getEmail())
                .claim("fullName", user.getFullName())
                .claim("role", user.getRole().name())
                .claim("hospitalId", user.getHospitalId())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(secretKey)
                .compact();
    }

    public MediFlowPrincipal parsePrincipal(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();

        Long userId = Long.valueOf(claims.getSubject());
        String email = claims.get("email", String.class);
        String fullName = claims.get("fullName", String.class);
        UserRole role = UserRole.valueOf(claims.get("role", String.class));
        Object rawHospital = claims.get("hospitalId");
        Long hospitalId = rawHospital instanceof Number num ? num.longValue() : null;

        return new MediFlowPrincipal(userId, email, fullName, role, hospitalId);
    }

    public boolean isValid(String token) {
        try {
            parsePrincipal(token);
            return true;
        } catch (JwtException | IllegalArgumentException ex) {
            return false;
        }
    }

    public long getExpirationSeconds() {
        return expirationSeconds;
    }
}
