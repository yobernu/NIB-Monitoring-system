package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.AuthRequests.ResetPasswordRequest;
import com.nibbank.monitor.controller.dto.AuthRequests.RolesRequest;
import com.nibbank.monitor.controller.dto.CreateUserRequest;
import com.nibbank.monitor.controller.dto.UserDTO;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.RoleRepository;
import com.nibbank.monitor.repository.UserRepository;
import com.nibbank.monitor.security.LoginAttemptService;
import com.nibbank.monitor.security.PasswordPolicy;
import com.nibbank.monitor.util.LogSanitizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Staff account administration — ROLE_ADMIN only.
 * Guard rails: administrators cannot disable themselves or drop their own admin role, and the last
 * enabled administrator can never be disabled or demoted (prevents total lock-out).
 */
@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "User Administration", description = "Provision staff accounts, update corporate profiles, assign RBAC roles, and manage credentials.")
public class UserController {

    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");
    private static final String ADMIN_ROLE = "ROLE_ADMIN";

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginAttemptService loginAttemptService;

    public UserController(UserRepository userRepository,
                          RoleRepository roleRepository,
                          PasswordEncoder passwordEncoder,
                          LoginAttemptService loginAttemptService) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
        this.loginAttemptService = loginAttemptService;
    }

    @Operation(summary = "List staff accounts", description = "Retrieves active staff accounts with profile metadata, assigned roles, and login statistics.")
    @GetMapping
    @Transactional(readOnly = true)
    public ResponseEntity<List<UserDTO>> getAllUsers() {
        return ResponseEntity.ok(userRepository.findAll().stream()
            .filter(u -> u.getDeletedAt() == null)
            .map(this::withLockState)
            .toList());
    }

    @Operation(summary = "Get staff account by ID", description = "Retrieves details for a single staff account.")
    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public ResponseEntity<UserDTO> getUserById(@PathVariable Long id) {
        return ResponseEntity.ok(withLockState(findUser(id)));
    }

    /** The stored account plus whether repeated sign-in failures have locked it right now. */
    private UserDTO withLockState(User user) {
        UserDTO dto = UserDTO.fromEntity(user);
        if (dto != null) {
            dto.setLocked(loginAttemptService.isLockedOut(user.getUsername()));
        }
        return dto;
    }

    /**
     * Releases a sign-in lockout without touching the password. The way back for a colleague who mistyped their
     * password more often than the limit on the settings page allows.
     */
    @Operation(summary = "Unlock a locked-out account",
               description = "Clears the recorded sign-in failures for one staff account so the user can try again immediately. The password is unchanged.")
    @PostMapping("/{id}/unlock")
    @Transactional(readOnly = true)
    public ResponseEntity<UserDTO> unlockUser(@PathVariable Long id, Authentication authentication) {
        User user = findUser(id);
        loginAttemptService.reset(user.getUsername());
        securityAudit.info("USER_UNLOCKED by={} user={}", actor(authentication), LogSanitizer.clean(user.getUsername()));
        return ResponseEntity.ok(withLockState(user));
    }

    /**
     * Clears every recorded sign-in failure, for accounts and for client addresses. A per-account unlock cannot
     * release an address that was throttled for password spraying, so this is the only way back when a tight
     * per-address limit has caught staff who share one address.
     */
    @Operation(summary = "Clear every sign-in lockout",
               description = "Clears the recorded sign-in failures for all accounts and all client addresses. Passwords are unchanged.")
    @PostMapping("/lockouts/clear")
    public ResponseEntity<Map<String, Object>> clearLockouts(Authentication authentication) {
        int cleared = loginAttemptService.clearAll();
        securityAudit.info("LOGIN_LOCKOUTS_CLEARED by={} keys={}", actor(authentication), cleared);
        return ResponseEntity.ok(Map.of("cleared", cleared));
    }

    @Operation(summary = "Create staff account", description = "Provisions a new staff user account with temporary credentials and assigned RBAC roles.")
    @PostMapping
    @Transactional
    public ResponseEntity<UserDTO> createUser(@Valid @RequestBody CreateUserRequest request, Authentication authentication) {
        String username = request.getUsername().trim();
        String email = request.getEmail().trim().toLowerCase(Locale.ROOT);

        if (userRepository.existsByUsernameIgnoreCase(username)) {
            throw ApiException.badRequest("Username already exists: " + username);
        }
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.badRequest("Email already exists: " + email);
        }
        PasswordPolicy.enforce(request.getPassword(), username);
        Set<Role> roles = resolveRoles(request.getRoles());

        User user = new User();
        user.setUsername(username);
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setFullName(request.getFullName().trim());
        user.setEmail(email);
        user.setDepartment(request.getDepartment() != null && !request.getDepartment().isBlank()
            ? request.getDepartment().trim() : "General Operations");
        user.setEnabled(true);
        user.setRoles(roles);
        // The administrator set a temporary password: the user must choose their own at first login
        user.setPasswordChangeRequired(true);

        User saved = userRepository.save(user);
        securityAudit.info("USER_CREATED by={} user={} roles={}", actor(authentication), LogSanitizer.clean(username), roleNames(roles));
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    /** Body {@code {"enabled": true|false}}; without a body the current state is toggled. */
    @Operation(summary = "Enable or disable staff account", description = "Toggles or sets the enabled status of a staff user account. Revokes active tokens upon disable.")
    @PutMapping("/{id}/status")
    @Transactional
    public ResponseEntity<UserDTO> updateUserStatus(@PathVariable Long id,
                                                    @RequestBody(required = false) Map<String, Boolean> body,
                                                    Authentication authentication) {
        User user = findUser(id);
        boolean enable = body != null && body.get("enabled") != null
            ? body.get("enabled")
            : !Boolean.TRUE.equals(user.getEnabled());

        if (!enable) {
            if (user.getUsername().equals(authentication.getName())) {
                throw ApiException.badRequest("You cannot disable your own account");
            }
            if (isEnabledAdmin(user) && userRepository.countEnabledUsersWithRole(ADMIN_ROLE) <= 1) {
                throw ApiException.badRequest("Cannot disable the last active administrator");
            }
            user.revokeIssuedTokens();
        }
        user.setEnabled(enable);
        User saved = userRepository.save(user);
        securityAudit.info("USER_STATUS_CHANGED by={} user={} enabled={}", actor(authentication), LogSanitizer.clean(user.getUsername()), enable);
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    @Operation(summary = "Assign roles to user", description = "Updates the set of RBAC roles granted to a staff member.")
    @PutMapping("/{id}/roles")
    @Transactional
    public ResponseEntity<UserDTO> updateUserRoles(@PathVariable Long id,
                                                   @Valid @RequestBody RolesRequest request,
                                                   Authentication authentication) {
        User user = findUser(id);
        Set<Role> newRoles = resolveRoles(request.roles());
        boolean losesAdmin = hasRole(user, ADMIN_ROLE) && newRoles.stream().noneMatch(r -> ADMIN_ROLE.equals(r.getName()));

        if (losesAdmin) {
            if (user.getUsername().equals(authentication.getName())) {
                throw ApiException.badRequest("You cannot remove your own administrator role");
            }
            if (Boolean.TRUE.equals(user.getEnabled()) && userRepository.countEnabledUsersWithRole(ADMIN_ROLE) <= 1) {
                throw ApiException.badRequest("Cannot remove the administrator role from the last active administrator");
            }
        }

        user.setRoles(newRoles);
        User saved = userRepository.save(user);
        securityAudit.info("USER_ROLES_CHANGED by={} user={} roles={}", actor(authentication), LogSanitizer.clean(user.getUsername()), roleNames(newRoles));
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    /** Administrative password reset: sets a temporary password, unlocks the account, forces a change at next login. */
    @Operation(summary = "Administrative password reset", description = "Resets user password, unlocks failed login locks, and flags account for mandatory change on next login.")
    @PutMapping("/{id}/password")
    @Transactional
    public ResponseEntity<UserDTO> resetPassword(@PathVariable Long id,
                                                 @Valid @RequestBody ResetPasswordRequest request,
                                                 Authentication authentication) {
        User user = findUser(id);
        PasswordPolicy.enforce(request.newPassword(), user.getUsername());
        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.setPasswordChangeRequired(true);
        user.revokeIssuedTokens();
        User saved = userRepository.save(user);
        loginAttemptService.reset(user.getUsername());
        securityAudit.info("USER_PASSWORD_RESET by={} user={}", actor(authentication), LogSanitizer.clean(user.getUsername()));
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    /** Edit profile fields (full name, e-mail, department). Username and credentials are not editable here. */
    @Operation(summary = "Update user profile details", description = "Updates full name, corporate email address, and department for an existing user.")
    @PutMapping("/{id}")
    @Transactional
    public ResponseEntity<UserDTO> updateProfile(@PathVariable Long id,
                                                 @Valid @RequestBody com.nibbank.monitor.controller.dto.AuthRequests.UpdateProfileRequest request,
                                                 Authentication authentication) {
        User user = findUser(id);
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (!email.equalsIgnoreCase(user.getEmail()) && userRepository.existsByEmailIgnoreCase(email)) {
            throw ApiException.badRequest("Email already exists: " + email);
        }
        user.setFullName(request.fullName().trim());
        user.setEmail(email);
        user.setDepartment(request.department() == null || request.department().isBlank()
            ? user.getDepartment() : request.department().trim());
        User saved = userRepository.save(user);
        securityAudit.info("USER_PROFILE_UPDATED by={} user={}", actor(authentication), LogSanitizer.clean(user.getUsername()));
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    /**
     * Soft delete: disables the account, revokes its sessions and hides it from the directory. The row is kept so
     * the username can never be reused and audit records stay attributable.
     */
    @Operation(summary = "Soft delete staff account", description = "Disables account and hides it from the directory while preserving identity attribution for past audit entries.")
    @DeleteMapping("/{id}")
    @Transactional
    public ResponseEntity<Void> deleteUser(@PathVariable Long id, Authentication authentication) {
        User user = findUser(id);
        if (user.getUsername().equals(authentication.getName())) {
            throw ApiException.badRequest("You cannot delete your own account");
        }
        if (isEnabledAdmin(user) && userRepository.countEnabledUsersWithRole(ADMIN_ROLE) <= 1) {
            throw ApiException.badRequest("Cannot delete the last active administrator");
        }
        user.setEnabled(false);
        user.setDeletedAt(java.time.LocalDateTime.now());
        user.revokeIssuedTokens();
        userRepository.save(user);
        loginAttemptService.reset(user.getUsername());
        securityAudit.info("USER_DELETED by={} user={}", actor(authentication), LogSanitizer.clean(user.getUsername()));
        return ResponseEntity.noContent().build();
    }

    private User findUser(Long id) {
        return userRepository.findById(id)
            .filter(u -> u.getDeletedAt() == null)
            .orElseThrow(() -> ApiException.notFound("User not found"));
    }

    private Set<Role> resolveRoles(Collection<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw ApiException.badRequest("At least one role must be assigned");
        }
        Set<Role> roles = new HashSet<>();
        for (String name : requested) {
            String roleName = name == null ? "" : name.trim();
            Role role = roleRepository.findByName(roleName)
                .orElseThrow(() -> ApiException.badRequest("Unknown role: " + LogSanitizer.clean(roleName)));
            roles.add(role);
        }
        return roles;
    }

    private static boolean hasRole(User user, String roleName) {
        return user.getRoles() != null && user.getRoles().stream().anyMatch(r -> roleName.equals(r.getName()));
    }

    private static boolean isEnabledAdmin(User user) {
        return Boolean.TRUE.equals(user.getEnabled()) && hasRole(user, ADMIN_ROLE);
    }

    private static List<String> roleNames(Set<Role> roles) {
        return roles.stream().map(Role::getName).sorted().toList();
    }

    private static String actor(Authentication authentication) {
        return LogSanitizer.clean(authentication != null ? authentication.getName() : "unknown");
    }
}
