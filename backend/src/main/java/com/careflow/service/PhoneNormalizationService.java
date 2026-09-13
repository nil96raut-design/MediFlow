package com.careflow.service;

import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Normalizes phone numbers to standard E.164 format (+[country code][subscriber number]).
 * Strips formatting artifacts: parentheses, dashes, whitespace, dots.
 */
@Service
public class PhoneNormalizationService {

    private static final Pattern NON_DIGIT_EXCEPT_PLUS = Pattern.compile("[^0-9+]");
    private static final Pattern MULTIPLE_PLUS = Pattern.compile("\\++");

    /**
     * Normalizes a phone string.
     * Default assumption: 10-digit numbers without international prefix are treated as Indian (+91).
     *
     * @param rawPhone Raw phone input from CSV
     * @return Optional containing E.164 normalized string, or empty if invalid
     */
    public Optional<String> normalize(String rawPhone) {
        if (rawPhone == null || rawPhone.isBlank()) {
            return Optional.empty();
        }

        // Strip whitespace, brackets, dashes
        String cleaned = NON_DIGIT_EXCEPT_PLUS.matcher(rawPhone.trim()).replaceAll("");
        cleaned = MULTIPLE_PLUS.matcher(cleaned).replaceAll("+");

        // Handle Indian national prefix: e.g. 09876543210 -> +919876543210
        if (cleaned.startsWith("0") && cleaned.length() == 11) {
            cleaned = "+91" + cleaned.substring(1);
        } else if (cleaned.matches("^[1-9][0-9]{9}$")) {
            // Standard 10-digit mobile number -> default to +91
            cleaned = "+91" + cleaned;
        } else if (cleaned.startsWith("91") && cleaned.length() == 12) {
            cleaned = "+" + cleaned;
        } else if (!cleaned.startsWith("+")) {
            cleaned = "+" + cleaned;
        }

        // E.164 validation: + followed by 10 to 15 digits
        String digitsOnly = cleaned.replace("+", "");
        if (digitsOnly.length() < 10 || digitsOnly.length() > 15) {
            return Optional.empty();
        }

        return Optional.of(cleaned);
    }
}
