package com.nibbank.monitor.service.parser;

public interface LogParser {
    boolean supports(String logLine, String serverFormat);
    ParsedLogResult parse(String logLine, String serverNameFallback);
}
