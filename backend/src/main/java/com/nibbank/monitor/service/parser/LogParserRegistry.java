package com.nibbank.monitor.service.parser;

import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class LogParserRegistry {

    private final List<LogParser> parsers;

    public LogParserRegistry(PipeDelimitedParser pipeParser,
                             XmlBracketedParser xmlParser,
                             StandardLogParser standardParser) {
        // Order of precedence: specialized first, fallback last
        this.parsers = List.of(pipeParser, xmlParser, standardParser);
    }

    public ParsedLogResult parseLogLine(String logLine, String serverFormat, String serverNameFallback) {
        if (logLine == null || logLine.isBlank()) {
            return null;
        }

        for (LogParser parser : parsers) {
            if (parser.supports(logLine, serverFormat)) {
                ParsedLogResult result = parser.parse(logLine, serverNameFallback);
                if (result != null) {
                    return result;
                }
            }
        }

        return null;
    }
}
