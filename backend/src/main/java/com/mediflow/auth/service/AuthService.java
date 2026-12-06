package com.mediflow.auth.service;

import com.mediflow.auth.domain.User;
import com.mediflow.auth.dto.AuthDtos;
import com.mediflow.auth.repository.UserRepository;
import com.mediflow.common.exception.DomainException;
import com.mediflow.common.exception.ErrorCode;
import com.mediflow.common.security.JwtService;
import com.mediflow.common.security.MediFlowPrincipal;
import com.mediflow.hospital.domain.Hospital;
import com.mediflow.hospital.repository.HospitalRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final HospitalRepository hospitalRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            HospitalRepository hospitalRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService
    ) {
        this.userRepository = userRepository;
        this.hospitalRepository = hospitalRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional(readOnly = true)
    public AuthDtos.LoginResponse login(AuthDtos.LoginRequest request) {
        User user = userRepository.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new DomainException(ErrorCode.UNAUTHORIZED, "Invalid email or password."));

        if (!user.isActive() || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new DomainException(ErrorCode.UNAUTHORIZED, "Invalid email or password.");
        }

        String token = jwtService.generateToken(user);
        return new AuthDtos.LoginResponse(
                token,
                "Bearer",
                jwtService.getExpirationSeconds(),
                toUserSummary(user)
        );
    }

    @Transactional(readOnly = true)
    public AuthDtos.UserSummary me(MediFlowPrincipal principal) {
        User user = userRepository.findById(principal.userId())
                .orElseThrow(() -> new DomainException(ErrorCode.UNAUTHORIZED, "User session no longer valid."));
        return toUserSummary(user);
    }

    private AuthDtos.UserSummary toUserSummary(User user) {
        String hospitalCode = "NET-ALL";
        String hospitalName = "All Network Hospitals";
        if (user.getHospitalId() != null) {
            Hospital hospital = hospitalRepository.findById(user.getHospitalId()).orElse(null);
            if (hospital != null) {
                hospitalCode = hospital.getHospitalCode();
                hospitalName = hospital.getName();
            }
        }
        return new AuthDtos.UserSummary(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.getHospitalId(),
                hospitalCode,
                hospitalName
        );
    }
}
