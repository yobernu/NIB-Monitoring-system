package com.nibbank.monitor.util;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class AmountsTest {

    @Test
    void parsesSignsSeparatorsAndCurrency() {
        assertEquals(new BigDecimal("2500.00"), Amounts.parse("2500.00").orElseThrow());
        assertEquals(new BigDecimal("-12.50"), Amounts.parse("-12.50").orElseThrow());
        assertEquals(new BigDecimal("-12.50"), Amounts.parse("(12.50)").orElseThrow());
        assertEquals(new BigDecimal("-12.50"), Amounts.parse("12.50-").orElseThrow());
        assertEquals(new BigDecimal("1234567.89"), Amounts.parse("ETB 1,234,567.89").orElseThrow());
        assertEquals(new BigDecimal("12.5"), Amounts.parse("12,5").orElseThrow(), "unambiguous decimal comma");
        assertEquals(new BigDecimal("1234"), Amounts.parse("1,234").orElseThrow(), "thousands separator");
    }

    @Test
    void rejectsWhatCannotBeStored() {
        assertTrue(Amounts.parse(null).isEmpty());
        assertTrue(Amounts.parse("-").isEmpty());
        assertTrue(Amounts.parse("N/A").isEmpty());
        assertTrue(Amounts.parse("1.2.3").isEmpty());
        assertTrue(Amounts.parse("99999999999999999999.99").isEmpty(), "does not fit DECIMAL(18,2)");
    }
}
