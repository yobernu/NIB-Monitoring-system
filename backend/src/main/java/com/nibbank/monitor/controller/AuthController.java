package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AuthResponse;
import com.nibbank.monitor.controller.dto.LoginRequest;
import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.security.JwtTokenProvider;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtTokenProvider tokenProvider,
                          UserRepository userRepository) {
        this.authenticationManager = authenticationManager;
        this.tokenProvider = tokenProvider;
        this.userRepository = userRepository;
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        Authentication authentication = authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword())
        );

        SecurityContextHolder.getContext().setAuthentication(authentication);
        String jwt = tokenProvider.generateToken(authentication);

        User user = userRepository.findByUsername(request.getUsername()).orElseThrow();

        List<String> roleNames = user.getRoles().stream()
            .map(Role::getName)
            .collect(Collectors.toList());

        List<String> permissions = new ArrayList<>();
        for (Role r : user.getRoles()) {
            for (Permission p : r.getPermissions()) {
                if (!permissions.contains(p.getName())) {
                    permissions.add(p.getName());
                }
            }
        }

        AuthResponse response = new AuthResponse(
            jwt,
            user.getUsername(),
            user.getFullName(),
            user.getEmail(),
            roleNames,
            permissions
        );

        return ResponseEntity.ok(response);
    }

    @GetMapping("/me")
    public ResponseEntity<?> getCurrentUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(401).body("Unauthenticated");
        }

        String username = authentication.getName();
        User user = userRepository.findByUsername(username).orElseThrow();

        List<String> roleNames = user.getRoles().stream().map(Role::getName).collect(Collectors.toList());
        List<String> permissions = new ArrayList<>();
        for (Role r : user.getRoles()) {
            for (Permission p : r.getPermissions()) {
                if (!permissions.contains(p.getName())) {
                    permissions.add(p.getName());
                }
            }
        }

        return ResponseEntity.ok(new AuthResponse(
            null,
            user.getUsername(),
            user.getFullName(),
            user.getEmail(),
            roleNames,
            permissions
        ));
    }
}
