package com.nibbank.monitor.util;

import java.util.regex.Pattern;

/**
 * FR-3.2: Nib Bank customer accounts are 12-digit numbers in the 7000 series (e.g. 700084380207).
 * Used by the "business transactions only" filter and to flag verified accounts in API responses.
 */
public final class NibAccounts {

    private static final Pattern CUSTOMER_ACCOUNT = Pattern.compile("7000\\d{8}");

    /** SQL LIKE pattern selecting 12-character values that start with 7000 (index range on account_number). */
    public static final String LIKE_PATTERN = "7000________";

    private NibAccounts() {
    }

    public static boolean isCustomerAccount(String account) {
        return account != null && CUSTOMER_ACCOUNT.matcher(account.trim()).matches();
    }
}
