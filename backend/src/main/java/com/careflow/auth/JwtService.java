package com.careflow.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Lightweight, self-contained HMAC-SHA256 JWT service.
 * Enforces cryptographic signature and expiration verification without external library bloat.
 */
@Service
public class JwtService {

    private final String secretKey;
    private final ObjectMapper objectMapper;

    public JwtService(@Value("${careflow.jwt.secret:careflow_dev_secret_key_minimum_32_bytes_long_for_hmac_sha256}") String secretKey,
                      ObjectMapper objectMapper) {
        this.secretKey = secretKey;
        this.objectMapper = objectMapper;
    }

    public String generateToken(UserPrincipal principal, long expirationMinutes) {
        try {
            Map<String, Object> header = Map.of("alg", "HS256", "typ", "JWT");
            long exp = Instant.now().plusSeconds(expirationMinutes * 60).getEpochSecond();

            Map<String, Object> claims = new HashMap<>();
            claims.put("sub", principal.username());
            claims.put("userId", principal.userId().toString());
            claims.put("role", principal.role().name());
            claims.put("tenantId", principal.tenantId().toString());
            claims.put("exp", exp);

            String encodedHeader = base64UrlEncode(objectMapper.writeValueAsBytes(header));
            String encodedClaims = base64UrlEncode(objectMapper.writeValueAsBytes(claims));
            String dataToSign = encodedHeader + "." + encodedClaims;
            String signature = sign(dataToSign);

            return dataToSign + "." + signature;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to generate JWT", e);
        }
    }

    public Optional<UserPrincipal> validateAndExtract(String token) {
        if (token == null || !token.contains(".")) {
            return Optional.empty();
        }

        try {
            String[] parts = token.split("\\.");
            if (parts.length != 3) {
                return Optional.empty();
            }

            String dataToSign = parts[0] + "." + parts[1];
            String expectedSignature = sign(dataToSign);

            if (!MessageDigestEquals(parts[2], expectedSignature)) {
                return Optional.empty();
            }

            byte[] claimsBytes = Base64.getUrlDecoder().decode(parts[1]);
            @SuppressWarnings("unchecked")
            Map<String, Object> claims = objectMapper.readValue(claimsBytes, Map.class);

            long exp = ((Number) claims.get("exp")).longValue();
            if (Instant.now().getEpochSecond() > exp) {
                return Optional.empty(); // Expired
            }

            UUID userId = UUID.fromString((String) claims.get("userId"));
            String username = (String) claims.get("sub");
            UserRole role = UserRole.valueOf((String) claims.get("role"));
            UUID tenantId = UUID.fromString((String) claims.get("tenantId"));

            return Optional.of(new UserPrincipal(userId, username, role, tenantId));
        } catch (Exception e) {
            return Optional.empty();
        }
    }

    private String sign(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        SecretKeySpec secretKeySpec = new SecretKeySpec(secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        mac.init(secretKeySpec);
        byte[] rawHmac = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        return base64UrlEncode(rawHmac);
    }

    private String base64UrlEncode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private boolean MessageDigestEquals(String a, String b) {
        if (a == null || b == null) return false;
        byte[] aBytes = a.getBytes(StandardCharsets.UTF_8);
        byte[] bBytes = b.getBytes(StandardCharsets.UTF_8);
        return java.security.MessageDigest.isEqual(aBytes, bBytes);
    }
}
