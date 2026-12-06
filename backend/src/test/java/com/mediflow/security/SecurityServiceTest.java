package com.mediflow.security;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.domain.UserRole;
import com.mediflow.common.config.AppProperties;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.security.JwtAuthFilter;
import com.mediflow.common.security.JwtService;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.support.UnitTestFixtures;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SecurityServiceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-06-15T10:00:00Z");

    private final HospitalAccessGuard guard = new HospitalAccessGuard();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void enforcesHospitalIsolationAndRejectsUnauthenticatedOrCrossHospitalAccess() {
        assertThatThrownBy(guard::currentPrincipal)
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.UNAUTHORIZED);

        MediFlowPrincipal hospitalAdmin = UnitTestFixtures.principal(2L, UserRole.HOSPITAL_ADMIN, 1L);
        authenticate(hospitalAdmin);

        assertThat(guard.resolveScopedHospitalId(null)).isEqualTo(1L);
        assertThat(guard.resolveScopedHospitalId(1L)).isEqualTo(1L);
        guard.assertHospitalAccess(1L);

        assertThatThrownBy(() -> guard.resolveScopedHospitalId(2L))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOSPITAL_ACCESS_DENIED);

        assertThatThrownBy(() -> guard.assertHospitalAccess(2L))
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOSPITAL_ACCESS_DENIED);
    }

    @Test
    void grantsNetworkAdminCrossHospitalVisibilityWhileBlockingHospitalWriteWithoutContext() {
        MediFlowPrincipal networkAdmin = UnitTestFixtures.principal(1L, UserRole.NETWORK_ADMIN, null);
        authenticate(networkAdmin);

        assertThat(guard.resolveScopedHospitalId(null)).isNull();
        assertThat(guard.resolveScopedHospitalId(3L)).isEqualTo(3L);
        guard.assertHospitalAccess(3L);

        assertThatThrownBy(guard::requireHospitalContext)
                .isInstanceOf(DomainException.class)
                .extracting(e -> ((DomainException) e).getErrorCode())
                .isEqualTo(ErrorCode.HOSPITAL_ACCESS_DENIED);
    }

    @Test
    void validatesJwtClaimsSignaturesExpirationAndFilterContextPopulation() throws Exception {
        AppProperties props = UnitTestFixtures.defaultAppProperties();
        JwtService jwtService = new JwtService(props, Clock.fixed(BASE_TIME, ZoneOffset.UTC), new MockEnvironment());

        User pharmacist = new User();
        ReflectionTestUtils.setField(pharmacist, "id", 44L);
        pharmacist.setEmail("pharm@city.med");
        pharmacist.setFullName("City Pharmacist");
        pharmacist.setRole(UserRole.PHARMACIST);
        pharmacist.setHospitalId(2L);

        String token = jwtService.generateToken(pharmacist);
        MediFlowPrincipal parsed = jwtService.parsePrincipal(token);

        assertThat(parsed.userId()).isEqualTo(44L);
        assertThat(parsed.role()).isEqualTo(UserRole.PHARMACIST);
        assertThat(parsed.hospitalId()).isEqualTo(2L);
        assertThat(jwtService.isValid(token)).isTrue();
        assertThat(jwtService.isValid(token.substring(0, token.length() - 2) + "xx")).isFalse();

        // Expired token rejected after TTL elapses
        JwtService laterJwtService = new JwtService(
                props, Clock.fixed(BASE_TIME.plusSeconds(3601), ZoneOffset.UTC), new MockEnvironment()
        );
        assertThat(laterJwtService.isValid(token)).isFalse();

        // Filter sets ROLE_PHARMACIST authority for valid token and clears context on invalid token
        JwtAuthFilter filter = new JwtAuthFilter(jwtService);
        MockHttpServletRequest validReq = new MockHttpServletRequest();
        validReq.addHeader("Authorization", "Bearer " + token);
        FilterChain chain1 = mock(FilterChain.class);
        filter.doFilter(validReq, new MockHttpServletResponse(), chain1);
        verify(chain1).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication().getAuthorities())
                .extracting(a -> a.getAuthority())
                .containsExactly("ROLE_PHARMACIST");

        SecurityContextHolder.clearContext();
        MockHttpServletRequest invalidReq = new MockHttpServletRequest();
        invalidReq.addHeader("Authorization", "Bearer invalid.jwt.payload");
        FilterChain chain2 = mock(FilterChain.class);
        filter.doFilter(invalidReq, new MockHttpServletResponse(), chain2);
        verify(chain2).doFilter(any(), any());
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    private void authenticate(MediFlowPrincipal principal) {
        var auth = new UsernamePasswordAuthenticationToken(principal, null, principal.authorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }
}
