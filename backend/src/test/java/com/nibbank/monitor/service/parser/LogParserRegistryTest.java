package com.nibbank.monitor.service.parser;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Strict routing: one parser per registered node format, no cross-format fallback. */
class LogParserRegistryTest {

    private final LogParserRegistry registry = new LogParserRegistry(
        List.of(new PipeDelimitedParser(), new XmlBracketedParser(), new T24LogParser()));

    @Test
    void routesByFormat() {
        assertInstanceOf(PipeDelimitedParser.class, registry.forFormat("PIPE_DELIMITED").orElseThrow());
        assertInstanceOf(XmlBracketedParser.class, registry.forFormat("xml_bracketed").orElseThrow());
        assertInstanceOf(T24LogParser.class, registry.forFormat("STRUCTURED_TEXT").orElseThrow());
        assertEquals(Set.of("PIPE_DELIMITED", "XML_BRACKETED", "STRUCTURED_TEXT"), registry.formats());
    }

    @Test
    @DisplayName("STANDARD is the historical alias of the T24 structured-text format")
    void standardAlias() {
        assertInstanceOf(T24LogParser.class, registry.forFormat("STANDARD").orElseThrow());
    }

    @Test
    void unknownFormatHasNoParser() {
        assertTrue(registry.forFormat("JSON_LINES").isEmpty());
        assertTrue(registry.forFormat(null).isEmpty());
    }

    @Test
    @DisplayName("A pipe line is not re-interpreted by another format's parser")
    void noCrossFormatFallback() {
        LogRecord pipe = ParserFixtures.rec("2026-10-01 10:00:00 | INFO | srv | Svc | hello");
        NodeContext t24 = ParserFixtures.node("nib-t24-core01", "STRUCTURED_TEXT");
        assertFalse(registry.forFormat("STRUCTURED_TEXT").orElseThrow().parse(pipe, t24).isParsed());
    }

    @Test
    void duplicateFormatsAreRefused() {
        assertThrows(IllegalStateException.class, () -> new LogParserRegistry(List.of(new T24LogParser(), new T24LogParser())));
    }
}
