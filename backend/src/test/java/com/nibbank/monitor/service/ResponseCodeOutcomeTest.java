package com.nibbank.monitor.service;

import com.nibbank.monitor.service.ResponseCodeDictionary.Outcome;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ResponseCodeOutcomeTest {

    @Test
    void classifiesIso8583Iso20022AndChannelWords() {
        assertEquals(Outcome.SUCCESS, ResponseCodeDictionary.outcomeOf("00"));
        assertEquals(Outcome.SUCCESS, ResponseCodeDictionary.outcomeOf("acsc"));
        assertEquals(Outcome.SUCCESS, ResponseCodeDictionary.outcomeOf("0"));
        assertEquals(Outcome.FAILURE, ResponseCodeDictionary.outcomeOf("51"));
        assertEquals(Outcome.FAILURE, ResponseCodeDictionary.outcomeOf("RJCT"));
        assertEquals(Outcome.FAILURE, ResponseCodeDictionary.outcomeOf("AC04"), "an ISO 20022 reason implies rejection");
        assertEquals(Outcome.PENDING, ResponseCodeDictionary.outcomeOf("ACSP"));
        assertEquals(Outcome.PENDING, ResponseCodeDictionary.outcomeOf("PDNG"));
        assertEquals(Outcome.UNKNOWN, ResponseCodeDictionary.outcomeOf("XYZW"));
        assertEquals(Outcome.UNKNOWN, ResponseCodeDictionary.outcomeOf(null));
        assertEquals(Outcome.UNKNOWN, ResponseCodeDictionary.outcomeOf(" "));
    }
}
