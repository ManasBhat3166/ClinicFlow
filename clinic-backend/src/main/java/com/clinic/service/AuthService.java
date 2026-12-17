package com.clinic.service;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import com.clinic.dto.LoginRequest;
import com.clinic.dto.LoginResponse;
import com.clinic.entity.User;
import com.clinic.repository.UserRepository;
import com.clinic.security.JwtService;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder;

    public AuthService(
            UserRepository userRepository,
            JwtService jwtService) {

        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    private boolean passwordMatches(String password, String hash) {
        try {
            return password != null && hash != null && passwordEncoder.matches(password, hash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    public LoginResponse login(LoginRequest request) {

        User user = userRepository
                .findByClinicIdAndMobile(
                        request.getClinicId(),
                        request.getMobile()
                )
                .orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid mobile number or password"));

        if (!user.isActive()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid mobile number or password");
        }

        if (!passwordMatches(request.getPassword(), user.getPasswordHash())) {

            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid mobile number or password");
        }

        String token = jwtService.generateToken(
                user.getMobile(),
                user.getId(),
                user.getClinicId(),
                user.getRole(),
                user.getSessionVersion()
        );

        return new LoginResponse(
                token,
                user.getId(),
                user.getClinicId(),
                user.getName(),
                user.getMobile(),
                user.getRole()
        );
    }
}