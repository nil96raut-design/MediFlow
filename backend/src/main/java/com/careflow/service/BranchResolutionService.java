package com.careflow.service;

import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Branch resolution service for multi-branch clinic networks.
 */
@Service
public class BranchResolutionService {

    private static final Map<String, String> KNOWN_BRANCHES = Map.of(
            "MHC", "Main Hospital Center",
            "WSC", "West Side Clinic",
            "DCC", "Downtown Care Center"
    );

    public String resolveBranch(String branchCode) {
        if (branchCode == null || branchCode.isBlank()) {
            return "MHC"; // Default branch
        }
        String upper = branchCode.trim().toUpperCase();
        return KNOWN_BRANCHES.containsKey(upper) ? upper : "MHC";
    }
}
