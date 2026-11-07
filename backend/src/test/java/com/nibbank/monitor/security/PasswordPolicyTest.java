package com.nibbank.monitor.security;

import com.nibbank.monitor.exception.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

class PasswordPolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"Str0ng!Passw0rd", "Temporary#Pass2026", "ሰላም-Nib-2026-Ok", "correct Horse 9 battery!"})
    void acceptsStrongPasswords(String pw) {
        assertTrue(PasswordPolicy.violations(pw, "emeliya").isEmpty(), PasswordPolicy.violations(pw, "emeliya").toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Sh0rt!pw", "nouppercase1!xx", "NOLOWERCASE1!XX", "NoDigitsHere!!x", "NoSymbols12345x"})
    void rejectsWeakPasswords(String pw) {
        assertFalse(PasswordPolicy.violations(pw, "emeliya").isEmpty());
    }

    @Test
    void rejectsPasswordContainingUsername() {
        assertFalse(PasswordPolicy.violations("Emeliya#2026xyz", "emeliya").isEmpty());
    }

    @Test
    void rejectsTooLongAndNull() {
        assertFalse(PasswordPolicy.violations("Aa1!" + "x".repeat(130), "u").isEmpty());
        assertFalse(PasswordPolicy.violations(null, "u").isEmpty());
    }

    @Test
    void enforceThrowsBadRequestListingAllViolations() {
        ApiException e = assertThrows(ApiException.class, () -> PasswordPolicy.enforce("abc", "u"));
        assertEquals(400, e.getStatus().value());
        assertTrue(e.getMessage().contains("12"));
        assertTrue(e.getMessage().contains("upper-case"));
    }
}
