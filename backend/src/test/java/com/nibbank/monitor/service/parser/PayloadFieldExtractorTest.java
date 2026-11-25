package com.nibbank.monitor.service.parser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Business fields from entry bodies — FT preferred, nothing invented, header values never overwritten. */
class PayloadFieldExtractorTest {

    private static ParsedLogResult extract(String body) {
        ParsedLogResult r = new ParsedLogResult();
        PayloadFieldExtractor.extract(body, r);
        return r;
    }

    @Test
    @DisplayName("An FT reference wins over other identifiers in the same payload")
    void ftPreferred() {
        assertEquals("FT26274ABC12", extract("{\"transactionId\":\"CH-998877\",\"requestId\":\"FT26274ABC12\"}").getTransactionId());
        assertEquals("FT26274ABC12", extract("<EndToEndId>FT26274ABC12;1</EndToEndId>").getTransactionId());
        assertEquals("CH-998877", extract("{\"transactionId\":\"CH-998877\"}").getTransactionId());
    }

    @Test
    @DisplayName("Words that merely contain FT/TX are not references")
    void boundaries() {
        assertNull(extract("SOFT1 LEFT26208ABCDE FTP upload done").getTransactionId());
        assertNull(extract("requestId is unrelated: {\"requestId\":\"abc-123\"}").getTransactionId());
    }

    @Test
    void responseCodesInAllShapes() {
        assertEquals("00", extract("<ResponseCode>00</ResponseCode>").getResponseCode());
        assertEquals("ACSC", extract("\"resultCode\": \"ACSC\"").getResponseCode());
        assertEquals("E101", extract("resultcode = E101 description=timeout").getResponseCode());
    }

    @Test
    void rejectReasonFromIsoStatus() {
        ParsedLogResult r = extract("<TxSts>RJCT</TxSts><StsRsnInf><Rsn><Prtry>NARR</Prtry></Rsn><AddtlInf>Invalid beneficiary</AddtlInf></StsRsnInf>");
        assertEquals("RJCT", r.getExecutionStatus());
        assertEquals("NARR: Invalid beneficiary", r.getReasonText());
    }

    @Test
    @DisplayName("ISO party elements are taken from their own block only")
    void partyBlocksAreBounded() {
        ParsedLogResult r = extract("<Dbtr><PstlAdr>x</PstlAdr></Dbtr><Cdtr><Nm>Creditor Only</Nm></Cdtr>");
        assertNull(r.getDebtorName(), "the creditor's name must not be read as the debtor's");
        assertEquals("Creditor Only", r.getCreditorName());
    }

    @Test
    @DisplayName("Values already set by the format header are kept")
    void headerValuesWin() {
        ParsedLogResult r = new ParsedLogResult();
        r.setTransactionId("TX-HEADER-1");
        r.setAmount(new BigDecimal("1.00"));
        PayloadFieldExtractor.extract("{\"transactionId\":\"FT26274ABC12\",\"amount\":\"5.00\"}", r);
        assertEquals("TX-HEADER-1", r.getTransactionId());
        assertEquals(0, new BigDecimal("1.00").compareTo(r.getAmount()));
    }

    @Test
    void nothingInventedForPlainText() {
        ParsedLogResult r = extract("Health check passed");
        assertNull(r.getTransactionId());
        assertNull(r.getAmount());
        assertNull(r.getCurrency());
        assertNull(r.getResponseCode());
    }
}
