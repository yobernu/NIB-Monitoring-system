package com.nibbank.monitor.util;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;

/** FR-3.2: Nib customer accounts are 12-digit 7000-series numbers. */
class NibAccountsTest {

    @ParameterizedTest
    @ValueSource(strings = {"700084380207", "700012345678", " 700000000001 "})
    void acceptsNibCustomerAccounts(String account) {
        assertTrue(NibAccounts.isCustomerAccount(account));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "70001234567", "7000123456789", "100012345678", "70001234567X", "7001 2345678", "+251911223344"})
    void rejectsEverythingElse(String account) {
        assertFalse(NibAccounts.isCustomerAccount(account));
    }

    @org.junit.jupiter.api.Test
    void rejectsNull() {
        assertFalse(NibAccounts.isCustomerAccount(null));
        assertEquals(12, NibAccounts.LIKE_PATTERN.length());
    }
}
