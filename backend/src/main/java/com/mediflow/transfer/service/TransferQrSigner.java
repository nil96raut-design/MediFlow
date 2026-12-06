package com.mediflow.transfer.service;

import com.mediflow.common.config.AppProperties;
import com.mediflow.transfer.domain.Transfer;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Locale;

@Component
public class TransferQrSigner {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;
    // Unambiguous Base32 alphabet (excludes 0/O and 1/I) for human-friendly fallback entry
    private static final char[] CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] secretBytes;

    public TransferQrSigner(AppProperties appProperties, Environment environment) {
        String rawSecret = appProperties != null && appProperties.security() != null
                ? appProperties.security().qrHmacSecret()
                : null;
        if (rawSecret != null && !rawSecret.isBlank()) {
            byte[] provided = rawSecret.getBytes(StandardCharsets.UTF_8);
            if (provided.length < MIN_SECRET_BYTES) {
                throw new IllegalStateException("QR_HMAC_SECRET must be at least 32 bytes (256 bits).");
            }
            this.secretBytes = provided;
        } else if (environment != null && environment.acceptsProfiles(Profiles.of("embedded", "test"))) {
            byte[] ephemeral = new byte[MIN_SECRET_BYTES];
            RANDOM.nextBytes(ephemeral);
            this.secretBytes = ephemeral;
        } else {
            throw new IllegalStateException("QR_HMAC_SECRET environment variable must be configured.");
        }
    }

    /**
     * Generates an opaque cryptographically random transfer tracking code
     * containing zero hospital, medicine, batch, or stock metadata.
     */
    public String generateOpaqueTrackingCode() {
        StringBuilder sb = new StringBuilder(16);
        sb.append("MFT-");
        for (int i = 0; i < 12; i++) {
            if (i > 0 && i % 4 == 0) {
                sb.append('-');
            }
            sb.append(CODE_ALPHABET[RANDOM.nextInt(CODE_ALPHABET.length)]);
        }
        return sb.toString();
    }

    /**
     * Normalizes manual code input or full tracking URLs (e.g., https://.../transfers/track/mft-abcd-efgh-jk23).
     */
    public static String normalizeTrackingCode(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            return null;
        }
        String trimmed = rawInput.trim();
        int trackIdx = trimmed.toLowerCase(Locale.ROOT).lastIndexOf("/track/");
        if (trackIdx >= 0) {
            trimmed = trimmed.substring(trackIdx + "/track/".length());
        }
        int qIdx = trimmed.indexOf('?');
        if (qIdx >= 0) trimmed = trimmed.substring(0, qIdx);
        int hIdx = trimmed.indexOf('#');
        if (hIdx >= 0) trimmed = trimmed.substring(0, hIdx);

        String upper = trimmed.trim().toUpperCase(Locale.ROOT);
        String stripped = upper.replace("-", "").replace(" ", "");
        if (stripped.startsWith("MFT") && stripped.length() == 15) {
            return "MFT-" + stripped.substring(3, 7) + "-" + stripped.substring(7, 11) + "-" + stripped.substring(11, 15);
        }
        return upper;
    }

    public String sign(Transfer transfer, String qrToken, Instant dispatchedAt) {
        String message = buildCanonicalMessage(transfer, qrToken, dispatchedAt);
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secretBytes, HMAC_ALG));
            byte[] digest = mac.doFinal(message.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to sign transfer QR payload", ex);
        }
    }

    public boolean verifyConstantTime(Transfer transfer, String providedToken, String providedSignature) {
        if (transfer.getQrToken() == null
                || transfer.getQrSignature() == null
                || transfer.getDispatchedAt() == null
                || providedToken == null
                || providedSignature == null) {
            return false;
        }
        boolean tokenMatches = MessageDigest.isEqual(
                transfer.getQrToken().getBytes(StandardCharsets.UTF_8),
                providedToken.trim().getBytes(StandardCharsets.UTF_8)
        );
        if (!tokenMatches) {
            return false;
        }
        String expectedSig = sign(transfer, transfer.getQrToken(), transfer.getDispatchedAt());
        return MessageDigest.isEqual(
                expectedSig.toLowerCase().getBytes(StandardCharsets.UTF_8),
                providedSignature.trim().toLowerCase().getBytes(StandardCharsets.UTF_8)
        );
    }

    private static String buildCanonicalMessage(Transfer transfer, String qrToken, Instant dispatchedAt) {
        return transfer.getId()
                + "|" + transfer.getTransferNumber()
                + "|" + transfer.getDonorHospitalId()
                + "|" + transfer.getReceiverHospitalId()
                + "|" + qrToken
                + "|" + dispatchedAt.toEpochMilli();
    }
}
