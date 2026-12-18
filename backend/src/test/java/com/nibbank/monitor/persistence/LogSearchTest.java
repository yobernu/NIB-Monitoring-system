package com.nibbank.monitor.persistence;

import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.persistence.LogSearch.Mode;
import com.nibbank.monitor.persistence.LogSearch.Plan;
import com.nibbank.monitor.persistence.LogSearch.Scope;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LogSearchTest {

    @Test
    @DisplayName("AUTO: words become a full-text prefix query; short words are dropped")
    void autoTextBecomesFullText() {
        Plan p = LogSearch.plan("  Transfer FAILED at ab  ", Scope.AUTO);
        assertEquals(Mode.FULL_TEXT, p.mode());
        assertEquals("+transfer* +failed*", p.booleanQuery());
    }

    @Test
    @DisplayName("Boolean-mode operators in user input cannot reach the full-text query")
    void operatorsAreStripped() {
        Plan p = LogSearch.plan("\"timeout\" -error +(payment) ~x* <a> @3", Scope.TEXT);
        assertEquals("+timeout* +error* +payment*", p.booleanQuery());
        assertFalse(p.booleanQuery().contains("\""));
        assertFalse(p.booleanQuery().contains("("));
    }

    @Test
    void wordCountIsBounded() {
        Plan p = LogSearch.plan("aaa bbb ccc ddd eee fff ggg hhh iii jjj", Scope.TEXT);
        assertEquals(LogSearch.MAX_WORDS, p.booleanQuery().split(" ").length);
        assertEquals(Mode.FULL_TEXT, LogSearch.plan("aaa aaa AAA", Scope.TEXT).mode());
        assertEquals("+aaa*", LogSearch.plan("aaa aaa AAA", Scope.TEXT).booleanQuery(), "duplicates collapse");
    }

    @Test
    @DisplayName("Input without an indexable word falls back to an escaped substring match")
    void noIndexableWordFallsBack() {
        assertEquals(Mode.SUBSTRING, LogSearch.plan("ab", Scope.AUTO).mode());
        assertEquals(Mode.SUBSTRING, LogSearch.plan("%", Scope.AUTO).mode());
        assertEquals(Mode.SUBSTRING, LogSearch.plan("_", Scope.TEXT).mode());
        assertEquals("\\%", LogSearch.escapeLike("%"));
        assertEquals("a\\_b\\\\c", LogSearch.escapeLike("a_b\\c"));
    }

    @Test
    @DisplayName("AUTO: a single token with a digit or formatted phone/account is an identifier")
    void autoIdentifier() {
        assertEquals(Mode.IDENTIFIER, LogSearch.plan("TX-A-100", Scope.AUTO).mode());
        assertEquals(Mode.IDENTIFIER, LogSearch.plan("700012345678", Scope.AUTO).mode());
        assertEquals(Mode.IDENTIFIER, LogSearch.plan("+251 922 334 455", Scope.AUTO).mode());
        assertEquals(Mode.FULL_TEXT, LogSearch.plan("TX 100 failed", Scope.AUTO).mode(), "whitespace with words means text");
        assertEquals(Mode.FULL_TEXT, LogSearch.plan("healthcheck", Scope.AUTO).mode(), "no digit means text");
    }

    @Test
    void explicitScopes() {
        assertEquals(Mode.TRANSACTION, LogSearch.plan("TX-1", Scope.TRANSACTION).mode());
        assertEquals(Mode.CUSTOMER, LogSearch.plan("700012345678", Scope.CUSTOMER).mode());
        assertEquals(Mode.FULL_TEXT, LogSearch.plan("TX-100", Scope.TEXT).mode());
    }

    @Test
    @DisplayName("Ethiopian mobile numbers match in local, international and partial prefix spellings")
    void phoneVariants() {
        List<String> v = LogSearch.customerVariants("0911 22-33-44");
        assertTrue(v.containsAll(List.of("0911223344", "+251911223344", "251911223344")), v.toString());
        assertTrue(LogSearch.customerVariants("+251711223344").contains("0711223344"));
        assertTrue(LogSearch.customerVariants("091122").contains("+25191122"));
        assertTrue(LogSearch.customerVariants("+251911").contains("0911"));
        assertEquals(List.of("700012345678"), LogSearch.customerVariants("700012345678"));
    }

    @Test
    void customerLookupsAreFlaggedForAudit() {
        assertTrue(LogSearch.plan("700012345678", Scope.AUTO).touchesCustomerData());
        assertTrue(LogSearch.plan("+251911223344", Scope.AUTO).touchesCustomerData());
        assertTrue(LogSearch.plan("123", Scope.CUSTOMER).touchesCustomerData());
        assertFalse(LogSearch.plan("TX-A-100", Scope.AUTO).touchesCustomerData());
        assertFalse(LogSearch.plan("timeout", Scope.AUTO).touchesCustomerData());
    }

    @Test
    void scopeParsing() {
        assertEquals(Scope.AUTO, Scope.parse(null));
        assertEquals(Scope.AUTO, Scope.parse(" "));
        assertEquals(Scope.CUSTOMER, Scope.parse("customer"));
        ApiException e = assertThrows(ApiException.class, () -> Scope.parse("EVERYTHING"));
        assertEquals(400, e.getStatus().value());
    }

    @Test
    @DisplayName("A digit fragment is a customer look-up whatever the scope, because messages carry account numbers")
    void digitFragmentsAreAudited() {
        assertTrue(LogSearch.plan("3555", Scope.TEXT).touchesCustomerData(), "an account tail typed into Message text");
        assertTrue(LogSearch.plan("700012345678", Scope.CUSTOMER).touchesCustomerData());
        assertTrue(LogSearch.plan("0911223344", Scope.AUTO).touchesCustomerData());
        assertFalse(LogSearch.plan("transfer failed", Scope.TEXT).touchesCustomerData(), "words are not a look-up");
        assertFalse(LogSearch.plan("TX-A-100", Scope.AUTO).touchesCustomerData(), "three digits cannot single out an account");
    }

    @Test
    @DisplayName("Both text modes require every word, however short the words are")
    void shortAndLongWordsBehaveTheSame() {
        assertEquals(Mode.SUBSTRING, LogSearch.plan("ab cd", Scope.TEXT).mode(), "no word long enough to index");
        assertEquals(Mode.FULL_TEXT, LogSearch.plan("abc def", Scope.TEXT).mode());
    }
}
