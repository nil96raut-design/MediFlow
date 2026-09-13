package com.careflow.service;

import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * Fuzzy doctor matching service.
 * Standardizes title prefixes ("Dr.", "Doctor") and matches aliases.
 */
@Service
public class DoctorMatchingService {

    private static final List<String> REGISTERED_DOCTORS = List.of(
            "Dr. Rajesh Verma",
            "Dr. Ananya Iyer",
            "Dr. Vikram Malhotra",
            "Dr. Sunita Rao"
    );

    public Optional<String> matchDoctor(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return Optional.empty();
        }

        String cleaned = rawName.trim();
        // Exact match
        for (String doc : REGISTERED_DOCTORS) {
            if (doc.equalsIgnoreCase(cleaned)) {
                return Optional.of(doc);
            }
        }

        // Fuzzy match without prefix
        String normalizedTarget = cleaned.replaceAll("(?i)^(dr\\.?|doctor)\\s+", "").trim();
        for (String doc : REGISTERED_DOCTORS) {
            String docNoPrefix = doc.replaceAll("(?i)^(dr\\.?|doctor)\\s+", "").trim();
            if (docNoPrefix.equalsIgnoreCase(normalizedTarget)) {
                return Optional.of(doc);
            }
        }

        // Return standardized format with "Dr." prefix as fallback for new doctors
        if (!cleaned.toLowerCase().startsWith("dr.") && !cleaned.toLowerCase().startsWith("doctor")) {
            return Optional.of("Dr. " + cleaned);
        }

        return Optional.of(cleaned);
    }
}
