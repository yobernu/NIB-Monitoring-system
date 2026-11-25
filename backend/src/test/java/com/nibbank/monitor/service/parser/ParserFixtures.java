package com.nibbank.monitor.service.parser;

import java.time.ZoneId;

/** Synthetic records and node contexts for parser tests (no production data). */
final class ParserFixtures {

    static final ZoneId ZONE = ZoneId.of("Africa/Addis_Ababa");

    private ParserFixtures() {
    }

    static NodeContext node(String name, String format) {
        return NodeContext.unregistered(name, format, ZONE);
    }

    /** An assembled entry: the first line plus any continuation lines separated by '\n'. */
    static LogRecord rec(String text) {
        int nl = text.indexOf('\n');
        return new LogRecord(nl < 0 ? text : text.substring(0, nl), text, 1, text.length(), false);
    }
}
