package com.nibbank.monitor.controller;

import com.nibbank.monitor.controller.dto.CreateUserRequest;
import com.nibbank.monitor.controller.dto.UpdateRolesRequest;
import com.nibbank.monitor.controller.dto.UserDTO;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.repository.RoleRepository;
import com.nibbank.monitor.repository.UserRepository;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;

    public UserController(UserRepository userRepository,
                          RoleRepository roleRepository,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.roleRepository = roleRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @GetMapping
    public ResponseEntity<List<UserDTO>> getAllUsers() {
        List<User> users = userRepository.findAll();
        List<UserDTO> dtoList = users.stream()
            .map(UserDTO::fromEntity)
            .collect(Collectors.toList());
        return ResponseEntity.ok(dtoList);
    }

    @GetMapping("/{id}")
    public ResponseEntity<UserDTO> getUserById(@PathVariable Long id) {
        return userRepository.findById(id)
            .map(u -> ResponseEntity.ok(UserDTO.fromEntity(u)))
            .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping
    public ResponseEntity<?> createUser(@Valid @RequestBody CreateUserRequest request) {
        if (userRepository.existsByUsername(request.getUsername())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Username already exists: " + request.getUsername()));
        }

        if (userRepository.existsByEmail(request.getEmail())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Email already exists: " + request.getEmail()));
        }

        User user = new User();
        user.setUsername(request.getUsername());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setFullName(request.getFullName());
        user.setEmail(request.getEmail());
        user.setDepartment(request.getDepartment() != null ? request.getDepartment() : "General Operations");
        user.setEnabled(true);

        Set<Role> roles = new HashSet<>();
        if (request.getRoles() != null && !request.getRoles().isEmpty()) {
            for (String roleName : request.getRoles()) {
                roleRepository.findByName(roleName).ifPresent(roles::add);
            }
        }
        if (roles.isEmpty()) {
            roleRepository.findByName("ROLE_OPERATOR").ifPresent(roles::add);
        }
        user.setRoles(roles);

        User saved = userRepository.save(user);
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    @PutMapping("/{id}/status")
    public ResponseEntity<?> toggleUserStatus(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Boolean> body) {

        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        User user = userOpt.get();
        if (body != null && body.containsKey("enabled")) {
            user.setEnabled(body.get("enabled"));
        } else {
            user.setEnabled(!Boolean.TRUE.equals(user.getEnabled()));
        }

        User saved = userRepository.save(user);
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }

    @PutMapping("/{id}/roles")
    public ResponseEntity<?> updateUserRoles(
            @PathVariable Long id,
            @RequestBody UpdateRolesRequest request) {

        Optional<User> userOpt = userRepository.findById(id);
        if (userOpt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }

        User user = userOpt.get();
        Set<Role> newRoles = new HashSet<>();
        if (request.getRoles() != null) {
            for (String rName : request.getRoles()) {
                roleRepository.findByName(rName).ifPresent(newRoles::add);
            }
        }

        user.setRoles(newRoles);
        User saved = userRepository.save(user);
        return ResponseEntity.ok(UserDTO.fromEntity(saved));
    }
}
