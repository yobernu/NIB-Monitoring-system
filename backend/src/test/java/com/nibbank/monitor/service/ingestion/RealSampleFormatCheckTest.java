package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogLevel;
import com.nibbank.monitor.service.parser.LogParser;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.parser.PipeDelimitedParser;
import com.nibbank.monitor.service.parser.T24LogParser;
import com.nibbank.monitor.service.parser.XmlBracketedParser;
import com.nibbank.monitor.service.watcher.FileInspector;
import com.nibbank.monitor.service.watcher.WatchFilePolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Opt-in format check against real node log files (go-live gate for each parser, in particular T24):
 * <pre>
 * NIB_FORMAT_CHECK_DIR=/secure/samples mvn test -Dtest=RealSampleFormatCheckTest
 * </pre>
 * The folder holds one sub-folder per format — {@code PIPE_DELIMITED/}, {@code XML_BRACKETED/},
 * {@code STRUCTURED_TEXT/} — with sample files (optionally .gz). Each file is streamed through the same
 * database-free pipeline as production (lines → entries → redaction → parser → noise filter) and only
 * <b>counts</b> are printed: no log content, no customer value, nothing is stored. Optional
 * {@code NIB_FORMAT_CHECK_ZONE} sets the zone of zone-less time stamps (default Africa/Addis_Ababa).
 */
@EnabledIfEnvironmentVariable(named = "NIB_FORMAT_CHECK_DIR", matches = ".+")
class RealSampleFormatCheckTest {

    private static final Map<String, LogParser> PARSERS = new java.util.LinkedHashMap<>();

    static {
        PARSERS.put(PipeDelimitedParser.FORMAT, new PipeDelimitedParser());
        PARSERS.put(XmlBracketedParser.FORMAT, new XmlBracketedParser());
        PARSERS.put(T24LogParser.FORMAT, new T24LogParser());
    }

    @Test
    void formatCheck() throws Exception {
        Path root = Path.of(System.getenv("NIB_FORMAT_CHECK_DIR"));
        String zoneName = System.getenv("NIB_FORMAT_CHECK_ZONE");
        ZoneId zone = ZoneId.of(zoneName == null || zoneName.isBlank() ? "Africa/Addis_Ababa" : zoneName);
        Clock clock = Clock.system(zone);
        StringBuilder report = new StringBuilder("\n# Format check (counts only)\n\n")
            .append("| Format | File # | MB | Lines | Entries | Parsed | Stored | Filtered | Skipped | Redacted | Future | Truncated | "
                + "Malformed lines | With reference | FT refs | With code | ERROR+ stored |\n")
            .append("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        Map<String, Long> reasons = new TreeMap<>();
        int files = 0;
        for (Map.Entry<String, LogParser> f : PARSERS.entrySet()) {
            Path dir = root.resolve(f.getKey());
            if (!Files.isDirectory(dir)) {
                continue;
            }
            List<Path> samples;
            try (Stream<Path> s = Files.list(dir)) {
                samples = s.filter(Files::isRegularFile).sorted().toList();
            }
            int n = 0;
            for (Path sample : samples) {
                n++;
                files++;
                NodeContext node = new NodeContext("format-check", null, f.getKey(), zone, zone, null, null, null, false, null);
                boolean gzip = WatchFilePolicy.isGzip(sample.getFileName().toString());
                long withRef = 0, ft = 0, withCode = 0, errors = 0, stored = 0;
                Map<LogLevel, Long> levels = new EnumMap<>(LogLevel.class);
                EntryStream stream;
                try (InputStream in = FileInspector.openContent(sample, gzip, Long.MAX_VALUE, 1000)) {
                    stream = new EntryStream(in, node, f.getValue(), clock, EntryStream.Limits.defaults(), 0, 0, false);
                    while (stream.advance()) {
                        PreparedLine p = stream.current();
                        if (p == null) {
                            continue;
                        }
                        stored++;
                        var e = p.toEntity(true);
                        levels.merge(e.getLogLevel(), 1L, Long::sum);
                        if (e.getTransactionId() != null) {
                            withRef++;
                            if (e.getTransactionId().startsWith("FT")) {
                                ft++;
                            }
                        }
                        if (e.getResponseCode() != null) {
                            withCode++;
                        }
                        if (e.getLogLevel() == LogLevel.ERROR || e.getLogLevel() == LogLevel.CRITICAL) {
                            errors++;
                        }
                    }
                }
                stream.skipReasons().forEach((k, v) -> reasons.merge(f.getKey() + " " + k, v, Long::sum));
                report.append(String.format(Locale.ROOT, "| %s | %d | %.1f | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d | %,d |%n",
                    f.getKey(), n, Files.size(sample) / 1048576.0, stream.lineNumber(), stream.entries(), stream.parsed(), stored,
                    stream.filtered(), stream.skipped(), stream.redacted(), stream.futureDated(), stream.truncatedEntries(),
                    stream.malformedLines(), withRef, ft, withCode, errors));
                report.append("  levels stored: ").append(levels).append('\n');
            }
        }
        report.append("\nSkip reasons: ").append(reasons.isEmpty() ? "none" : reasons).append('\n');
        System.out.println(report);
        assertTrue(files > 0, "no sample files under " + root + "/{PIPE_DELIMITED,XML_BRACKETED,STRUCTURED_TEXT}");
    }
}
