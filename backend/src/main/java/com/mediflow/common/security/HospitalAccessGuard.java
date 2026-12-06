package com.mediflow.common.security;

import com.mediflow.auth.domain.UserRole;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Objects;

@Component
public class HospitalAccessGuard {

    public MediFlowPrincipal currentPrincipal() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof MediFlowPrincipal principal)) {
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Authenticated user context is required.");
        }
        return principal;
    }

    public Long resolveScopedHospitalId(Long requestedHospitalId) {
        MediFlowPrincipal principal = currentPrincipal();
        if (principal.role() == UserRole.NETWORK_ADMIN) {
            return requestedHospitalId;
        }
        if (principal.hospitalId() == null) {
            throw new DomainException(ErrorCode.HOSPITAL_ACCESS_DENIED, "User has no assigned hospital.");
        }
        if (requestedHospitalId != null && !Objects.equals(requestedHospitalId, principal.hospitalId())) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Cross-hospital access is prohibited for hospital-scoped accounts."
            );
        }
        return principal.hospitalId();
    }

    public Long requireHospitalContext() {
        MediFlowPrincipal principal = currentPrincipal();
        if (principal.hospitalId() == null) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "Hospital-scoped account is required to mutate hospital inventory."
            );
        }
        return principal.hospitalId();
    }

    public void assertHospitalAccess(Long targetHospitalId) {
        MediFlowPrincipal principal = currentPrincipal();
        if (principal.role() == UserRole.NETWORK_ADMIN) {
            return;
        }
        if (!Objects.equals(principal.hospitalId(), targetHospitalId)) {
            throw new DomainException(
                    ErrorCode.HOSPITAL_ACCESS_DENIED,
                    "You cannot access or modify inventory for another hospital."
            );
        }
    }
}
