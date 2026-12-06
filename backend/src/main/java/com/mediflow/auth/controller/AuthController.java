package com.mediflow.auth.controller;

import com.mediflow.auth.dto.AuthDtos;
import com.mediflow.auth.service.AuthService;
import com.mediflow.common.security.HospitalAccessGuard;
import com.mediflow.common.web.ApiResponse;
import com.mediflow.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final HospitalAccessGuard accessGuard;
    private final Clock clock;

    public AuthController(AuthService authService, HospitalAccessGuard accessGuard, Clock clock) {
        this.authService = authService;
        this.accessGuard = accessGuard;
        this.clock = clock;
    }

    @PostMapping("/login")
    public ApiResponse<AuthDtos.LoginResponse> login(
            @Valid @RequestBody AuthDtos.LoginRequest request,
            HttpServletRequest httpRequest
    ) {
        return ApiResponse.ok(
                authService.login(request),
                RequestIdFilter.resolveRequestId(httpRequest),
                clock.instant()
        );
    }

    @GetMapping("/me")
    public ApiResponse<AuthDtos.UserSummary> me(HttpServletRequest httpRequest) {
        return ApiResponse.ok(
                authService.me(accessGuard.currentPrincipal()),
                RequestIdFilter.resolveRequestId(httpRequest),
                clock.instant()
        );
    }
}
