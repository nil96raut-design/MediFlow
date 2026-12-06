package com.mediflow.common.security;

import com.mediflow.auth.domain.UserRole;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Collection;
import java.util.List;

public record MediFlowPrincipal(
        Long userId,
        String email,
        String fullName,
        UserRole role,
        Long hospitalId
) {
    public Collection<? extends GrantedAuthority> authorities() {
        return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
    }
}
