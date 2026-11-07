package com.nibbank.monitor.security;

import com.nibbank.monitor.entity.User;
import com.nibbank.monitor.repository.UserRepository;
import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Optional;

/**
 * Authenticates requests carrying {@code Authorization: Bearer <jwt>}.
 * A token is accepted only if it is validly signed, unexpired, issued by this service, belongs to an
 * existing <b>enabled</b> account, and was issued after the account's last credential change
 * (password change/reset, logout, disable). Authorities are loaded from the database on every request.
 * <p>
 * Accounts flagged {@code passwordChangeRequired} may only reach {@code /api/auth/**}.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String PASSWORD_CHANGE_REQUIRED = "PASSWORD_CHANGE_REQUIRED";

    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;
    private final ApiErrorWriter errorWriter;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider, UserRepository userRepository, ApiErrorWriter errorWriter) {
        this.tokenProvider = tokenProvider;
        this.userRepository = userRepository;
        this.errorWriter = errorWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String jwt = bearerToken(request);
        if (jwt != null) {
            Optional<User> user = tokenProvider.parse(jwt).flatMap(this::resolveActiveUser);
            if (user.isPresent()) {
                User u = user.get();
                UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(u.getUsername(), null, UserAuthorities.of(u));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                SecurityContextHolder.getContext().setAuthentication(authentication);

                if (u.isPasswordChangeRequired() && !isAuthEndpoint(request)) {
                    errorWriter.write(request, response, HttpServletResponse.SC_FORBIDDEN, PASSWORD_CHANGE_REQUIRED,
                        "You must change your password before continuing");
                    return;
                }
            } else {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private Optional<User> resolveActiveUser(Claims claims) {
        return userRepository.findByUsername(claims.getSubject())
            .filter(u -> Boolean.TRUE.equals(u.getEnabled()))
            .filter(u -> issuedAfterLastCredentialChange(claims, u));
    }

    private static boolean issuedAfterLastCredentialChange(Claims claims, User user) {
        Instant stamp = user.getCredentialsUpdatedAt();
        if (stamp == null) {
            return true;
        }
        Instant issuedAt = claims.getIssuedAt().toInstant();
        return !issuedAt.isBefore(stamp);
    }

    private static boolean isAuthEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.startsWith("/api/auth/");
    }

    private static String bearerToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (StringUtils.hasText(header) && header.startsWith("Bearer ")) {
            String token = header.substring(7).trim();
            return token.isEmpty() ? null : token;
        }
        return null;
    }
}
