package com.nibbank.monitor.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TransactionRefsTest {

    @Test
    void findsStandaloneFtReferencesAndStripsHistorySuffix() {
        assertEquals("FT26208HRF1H", TransactionRefs.findFt("<OrgnlTxId>FT26208HRF1H</OrgnlTxId>").orElseThrow());
        assertEquals("FT26208HRF1H", TransactionRefs.findFt("ref FT26208HRF1H;1 posted").orElseThrow());
        assertTrue(TransactionRefs.findFt("LEFT26208ABCDE SHIFTFT26208ABCDE FTP FT2620 FT26208HRF1HX").isEmpty());
    }

    @Test
    void findsChannelReferencesWithBoundaries() {
        assertEquals("TX-NIB-10004", TransactionRefs.findTx("what happened to TX-NIB-10004?").orElseThrow());
        assertEquals("TX12345", TransactionRefs.findTx("id TX12345 ok").orElseThrow());
        assertTrue(TransactionRefs.findTx("SOFTX-1 ATX-123 TX1 TX-").isEmpty());
    }

    @Test
    void ftWinsAndUserTextIsCaseInsensitive() {
        assertEquals("FT26208HRF1H", TransactionRefs.findAny("TX-AB-1 then FT26208HRF1H").orElseThrow());
        assertEquals("FT26208HRF1H", TransactionRefs.findInUserText("trace ft26208hrf1h please").orElseThrow());
        assertTrue(TransactionRefs.isReference("FT26208HRF1H"));
        assertTrue(TransactionRefs.isReference("TX-UC-1"));
        assertFalse(TransactionRefs.isReference("SOFT1"));
        assertTrue(TransactionRefs.findAny(null).isEmpty());
    }
}
