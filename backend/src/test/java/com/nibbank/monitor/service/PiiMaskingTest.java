package com.nibbank.monitor.service;

import com.nibbank.monitor.controller.dto.LogEntryDTO;
import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.entity.LogLevel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/** FR-4.1 — default masking used by the log viewer / ledger DTOs. */
class PiiMaskingTest {

    @ParameterizedTest(name = "maskPhone({0}) = {1}")
    @CsvSource({
        "+251911223344, +2519****3344",
        "'  +251911223344  ', +2519****3344",
        "0911223344, 09****3344",
        "251911223344, 2519****3344",
        "123456, ****",
        "1, ****"
    })
    void maskPhone(String in, String expected) {
        assertEquals(expected, PiiAuditService.maskPhone(in));
    }

    @ParameterizedTest(name = "maskAccount({0}) = {1}")
    @CsvSource({
        "700084380207, 7000****0207",
        "1000123456789, 1000****6789",
        "1234567, 1234****4567",
        "123456, ****"
    })
    void maskAccount(String in, String expected) {
        assertEquals(expected, PiiAuditService.maskAccount(in));
    }

    @Test
    void nullAndBlank() {
        assertNull(PiiAuditService.maskPhone(null));
        assertNull(PiiAuditService.maskPhone(" "));
        assertNull(PiiAuditService.maskAccount(null));
        assertNull(PiiAuditService.maskAccount(""));
    }

    @Test
    void maskedValueNeverContainsFullNumber() {
        String acc = "700084380207";
        String phone = "+251911223344";
        assertFalse(PiiAuditService.maskAccount(acc).contains(acc));
        assertFalse(PiiAuditService.maskPhone(phone).contains(phone));
    }

    private LogEntry entryWithPii() {
        LogEntry e = new LogEntry();
        e.setId(1L);
        e.setTimestamp(LocalDateTime.now());
        e.setLogLevel(LogLevel.INFO);
        e.setServerName("nib-superapp-srv01");
        e.setServiceName("TransferService");
        e.setTransactionId("TX-1");
        e.setPhoneNumber("+251911223344");
        e.setAccountNumber("700084380207");
        e.setCreditorAccount("1000123456789");
        e.setMessage("Customer initiated transfer");
        e.setRawLog("2026-10-01 | INFO | nib-superapp-srv01 | TransferService | TX-1 | +251911223344 | 700084380207 | 1.00 | Customer initiated transfer");
        return e;
    }

    @Test
    void dtoMasksStructuredPiiFields() {
        LogEntryDTO dto = LogEntryDTO.fromEntity(entryWithPii(), true);
        assertEquals("+2519****3344", dto.getPhoneNumber());
        assertEquals("7000****0207", dto.getAccountNumber());
        assertEquals("1000****6789", dto.getCreditorAccount());
    }

    @Test
    void dtoUnmaskedModeReturnsPlainValues() {
        LogEntryDTO dto = LogEntryDTO.fromEntity(entryWithPii(), false);
        assertEquals("+251911223344", dto.getPhoneNumber());
        assertEquals("700084380207", dto.getAccountNumber());
    }

    /**
     * Security case (NFR-1.4 / acceptance criterion 1 "Zero Data Leakage"):
     * the masked DTO still ships rawLog verbatim, which contains the plaintext
     * phone and account. Expected to FAIL until rawLog is masked or dropped.
     */
    @Test
    void maskedDtoDoesNotLeakPiiThroughRawLog() {
        LogEntryDTO dto = LogEntryDTO.fromEntity(entryWithPii(), true);
        String raw = String.valueOf(dto.getRawLog());
        assertFalse(raw.contains("+251911223344"), "plaintext phone leaked via rawLog");
        assertFalse(raw.contains("700084380207"), "plaintext account leaked via rawLog");
    }
}
