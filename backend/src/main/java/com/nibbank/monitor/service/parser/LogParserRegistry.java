package com.nibbank.monitor.service.parser;

import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/**
 * One parser per node log format, chosen by the node's registered format only. There is no cross-format fallback:
 * an entry the node's parser cannot read is skipped and counted, never re-interpreted by another parser.
 */
@Service
public class LogParserRegistry {

    private final Map<String, LogParser> byFormat;

    public LogParserRegistry(List<LogParser> parsers) {
        Map<String, LogParser> map = new TreeMap<>();
        for (LogParser p : parsers) {
            if (map.put(p.format(), p) != null) {
                throw new IllegalStateException("Two parsers registered for format " + p.format());
            }
        }
        this.byFormat = Collections.unmodifiableMap(map);
    }

    /** The parser of a node format ({@code STANDARD} is read as {@code STRUCTURED_TEXT}). */
    public Optional<LogParser> forFormat(String format) {
        return Optional.ofNullable(byFormat.get(NodeContext.normaliseFormat(format)));
    }

    public Set<String> formats() {
        return byFormat.keySet();
    }
}
