package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AuthRequests.ChangePasswordRequest;
import com.nibbank.monitor.controller.dto.AuthResponse;
import com.nibbank.monitor.controller.dto.LoginRequest;
import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.security.JwtTokenProvider;
import com.nibbank.monitor.security.LoginAttemptService;
import com.nibbank.monitor.security.PasswordPolicy;
import com.nibbank.monitor.util.LogSanitizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Authentication endpoints. Only {@code POST /api/auth/login} is public.
 * Failed logins return one generic message (no username enumeration) and are rate limited per
 * username and per client IP.
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication & Session", description = "Endpoints for staff authentication, session introspection, and credential management.")
public class AuthController {

    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");
    static final String INVALID_CREDENTIALS = "Invalid username or password";

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;
    private final LoginAttemptService loginAttemptService;
    private final PasswordEncoder passwordEncoder;
    private final boolean simulationEnabled;

    public AuthController(AuthenticationManager authenticationManager,
                          JwtTokenProvider tokenProvider,
                          UserRepository userRepository,
                          LoginAttemptService loginAttemptService,
                          PasswordEncoder passwordEncoder,
                          @Value("${nib.features.simulation-enabled:false}") boolean simulationEnabled) {
        this.authenticationManager = authenticationManager;
        this.tokenProvider = tokenProvider;
        this.userRepository = userRepository;
        this.loginAttemptService = loginAttemptService;
        this.passwordEncoder = passwordEncoder;
        this.simulationEnabled = simulationEnabled;
    }

    @Operation(
        summary = "Staff authentication",
        description = "Authenticates banking staff with username and password, returning a signed JWT Bearer token, granted roles, and permissions."
    )
    @SecurityRequirements // Public endpoint — no token required
    @PostMapping("/login")
    @Transactional
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        String username = request.getUsername().trim();
        String ip = httpRequest.getRemoteAddr();

        if (loginAttemptService.isBlocked(username, ip)) {
            securityAudit.warn("LOGIN_BLOCKED user={} ip={}", LogSanitizer.clean(username), LogSanitizer.clean(ip));
            throw ApiException.tooManyRequests("Too many failed login attempts. Try again later.");
        }

        try {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(username, request.getPassword()));
        } catch (AuthenticationException e) {
            loginAttemptService.recordFailure(username, ip);
            securityAudit.warn("LOGIN_FAILED user={} ip={} reason={}", LogSanitizer.clean(username), LogSanitizer.clean(ip),
                e.getClass().getSimpleName());
            throw ApiException.unauthorized(INVALID_CREDENTIALS);
        }

        loginAttemptService.recordSuccess(username);
        User user = userRepository.findByUsername(username)
            .orElseThrow(() -> ApiException.unauthorized(INVALID_CREDENTIALS));
        user.setLastLoginAt(LocalDateTime.now());
        userRepository.save(user);

        securityAudit.info("LOGIN_SUCCESS user={} ip={} passwordChangeRequired={}", LogSanitizer.clean(user.getUsername()),
            LogSanitizer.clean(ip), user.isPasswordChangeRequired());
        return ResponseEntity.ok(toResponse(user, tokenProvider.generateToken(user.getUsername())));
    }

    @Operation(summary = "Get current authenticated staff profile", description = "Returns full profile, assigned roles, and de-duplicated permissions for the calling staff member.")
    @GetMapping("/me")
    @PreAuthorize("isAuthenticated()")
    @Transactional(readOnly = true)
    public ResponseEntity<AuthResponse> getCurrentUser(Authentication authentication) {
        User user = currentUser(authentication);
        return ResponseEntity.ok(toResponse(user, null));
    }

    /** Self-service password change; returns a fresh token because all earlier tokens are revoked. */
    @Operation(summary = "Change own password", description = "Allows the logged-in staff member to change their password adhering to corporate complexity rules. Revokes previous tokens.")
    @PutMapping("/password")
    @PreAuthorize("isAuthenticated()")
    @Transactional
    public ResponseEntity<AuthResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request,
                                                       Authentication authentication,
                                                       HttpServletRequest httpRequest) {
        User user = currentUser(authentication);
        String ip = httpRequest.getRemoteAddr();

        if (loginAttemptService.isBlocked(user.getUsername(), ip)) {
            throw ApiException.tooManyRequests("Too many failed attempts. Try again later.");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            loginAttemptService.recordFailure(user.getUsername(), ip);
            securityAudit.warn("PASSWORD_CHANGE_FAILED user={} ip={} reason=bad_current_password",
                LogSanitizer.clean(user.getUsername()), LogSanitizer.clean(ip));
            // 400, not 401: the session itself is valid
            throw ApiException.badRequest("Current password is incorrect");
        }
        PasswordPolicy.enforce(request.newPassword(), user.getUsername());
        if (passwordEncoder.matches(request.newPassword(), user.getPassword())) {
            throw ApiException.badRequest("New password must be different from the current password");
        }

        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.setPasswordChangeRequired(false);
        user.revokeIssuedTokens();
        userRepository.save(user);
        loginAttemptService.recordSuccess(user.getUsername());

        securityAudit.info("PASSWORD_CHANGED user={} ip={}", LogSanitizer.clean(user.getUsername()), LogSanitizer.clean(ip));
        return ResponseEntity.ok(toResponse(user, tokenProvider.generateToken(user.getUsername())));
    }

    /** Revokes every token issued to the caller so far. */
    @PostMapping("/logout")
    @PreAuthorize("isAuthenticated()")
    @Transactional
    public ResponseEntity<Void> logout(Authentication authentication, HttpServletRequest httpRequest) {
        User user = currentUser(authentication);
        user.revokeIssuedTokens();
        userRepository.save(user);
        securityAudit.info("LOGOUT user={} ip={}", LogSanitizer.clean(user.getUsername()), LogSanitizer.clean(httpRequest.getRemoteAddr()));
        return ResponseEntity.noContent().build();
    }

    private User currentUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw ApiException.unauthorized("Authentication required");
        }
        return userRepository.findByUsername(authentication.getName())
            .orElseThrow(() -> ApiException.unauthorized("Authentication required"));
    }

    private AuthResponse toResponse(User user, String token) {
        List<String> roleNames = user.getRoles().stream().map(Role::getName).sorted().toList();
        Set<String> permissions = new LinkedHashSet<>();
        for (Role r : user.getRoles()) {
            for (Permission p : r.getPermissions()) {
                permissions.add(p.getName());
            }
        }
        AuthResponse response = new AuthResponse(token, user.getUsername(), user.getFullName(), user.getEmail(),
            new ArrayList<>(roleNames), new ArrayList<>(permissions));
        response.setPasswordChangeRequired(user.isPasswordChangeRequired());
        response.setFeatures(Map.of("simulationEnabled", simulationEnabled));
        return response;
    }
}
