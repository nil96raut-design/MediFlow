package com.careflow.auth;

/**
 * Role hierarchy for CareFlow AI multi-tenant RBAC.
 */
public enum UserRole {
    PLATFORM_ADMIN,
    CLINIC_ADMIN,
    RECEPTIONIST,
    DOCTOR,
    STAFF,
    PATIENT
}
