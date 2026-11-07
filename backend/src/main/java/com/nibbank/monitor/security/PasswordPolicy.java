package com.nibbank.monitor.security;

import com.nibbank.monitor.exception.ApiException;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Staff password policy (bank baseline):
 * 12–128 characters, at least one upper-case letter, lower-case letter, digit and symbol,
 * and must not contain the username.
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 12;
    public static final int MAX_LENGTH = 128;

    private PasswordPolicy() {
    }

    public static List<String> violations(String password, String username) {
        List<String> v = new ArrayList<>();
        if (password == null || password.length() < MIN_LENGTH) {
            v.add("Password must be at least " + MIN_LENGTH + " characters long");
        }
        if (password != null && password.length() > MAX_LENGTH) {
            v.add("Password must be at most " + MAX_LENGTH + " characters long");
        }
        String pw = password == null ? "" : password;
        if (pw.chars().noneMatch(Character::isUpperCase)) v.add("Password must contain an upper-case letter");
        if (pw.chars().noneMatch(Character::isLowerCase)) v.add("Password must contain a lower-case letter");
        if (pw.chars().noneMatch(Character::isDigit)) v.add("Password must contain a digit");
        if (pw.chars().allMatch(Character::isLetterOrDigit)) v.add("Password must contain a symbol");
        if (username != null && username.trim().length() >= 3
            && pw.toLowerCase(Locale.ROOT).contains(username.trim().toLowerCase(Locale.ROOT))) {
            v.add("Password must not contain the username");
        }
        return v;
    }

    public static void enforce(String password, String username) {
        List<String> v = violations(password, username);
        if (!v.isEmpty()) {
            throw ApiException.badRequest(String.join("; ", v));
        }
    }
}
