package com.nibbank.monitor.security;

import com.nibbank.monitor.entity.Permission;
import com.nibbank.monitor.entity.Role;
import com.nibbank.monitor.entity.User;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Maps a user's roles and permissions to Spring Security authorities:
 * role names as-is ({@code ROLE_ADMIN}) and permission names as-is ({@code PII_DECRYPT}),
 * so controllers can use {@code hasRole('ADMIN')} and {@code hasAuthority('PII_DECRYPT')}.
 */
public final class UserAuthorities {

    private UserAuthorities() {
    }

    public static Set<GrantedAuthority> of(User user) {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        if (user.getRoles() == null) {
            return authorities;
        }
        for (Role role : user.getRoles()) {
            authorities.add(new SimpleGrantedAuthority(role.getName()));
            if (role.getPermissions() != null) {
                for (Permission p : role.getPermissions()) {
                    authorities.add(new SimpleGrantedAuthority(p.getName()));
                }
            }
        }
        return authorities;
    }
}
