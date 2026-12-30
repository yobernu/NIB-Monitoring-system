package com.nibbank.monitor.service.ingestion;

import com.nibbank.monitor.entity.LogEntry;
import com.nibbank.monitor.service.parser.LogParser;
import com.nibbank.monitor.service.parser.NodeContext;
import com.nibbank.monitor.service.parser.PipeDelimitedParser;
import com.nibbank.monitor.service.parser.T24LogParser;
import com.nibbank.monitor.service.parser.XmlBracketedParser;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The sample log files shipped under {@code src/main/resources/sample-logs} are the demo telemetry of a
 * development instance, and the data behind the Logs page's date range. They are files, so nothing stops a
 * malformed line from being added to one: this test reads every file through the same parsers production uses
 * and fails if a line would be skipped, if a folder does not name a node, or if the history no longer covers the
 * week the documentation promises.
 */
class SampleLogFilesTest {

    private static final ZoneId ZONE = ZoneId.of("Africa/Addis_Ababa");

    /** Node folder -> the parser of that node's format (the same pairing DataInitializer seeds). */
    private static final Map<String, LogParser> NODES = new LinkedHashMap<>();

    static {
        NODES.put("nib-superapp-srv01", new PipeDelimitedParser());
        NODES.put("nib-wso2-esb01", new XmlBracketedParser());
        NODES.put("nib-ethswitch-gw01", new XmlBracketedParser());
        NODES.put("nib-t24-core01", new T24LogParser());
    }

    private record Sample(String node, String file, List<LogEntry> entries) {
    }

    private static List<Sample> read() throws Exception {
        Resource[] files = new PathMatchingResourcePatternResolver().getResources("classpath*:sample-logs/*/*.log");
        assertTrue(files.length > 0, "no sample log files on the classpath");
        List<Sample> samples = new ArrayList<>();
        for (Resource file : files) {
            String location = file.getURL().toString();
            String relative = location.substring(location.lastIndexOf("sample-logs/") + "sample-logs/".length());
            String node = relative.substring(0, relative.indexOf('/'));
            LogParser parser = NODES.get(node);
            assertNotNull(parser, "sample folder '" + node + "' does not name a seeded node: " + NODES.keySet());

            NodeContext context = new NodeContext(node, null, parser.format(), ZONE, ZONE, null, null, null, false, null);
            List<LogEntry> entries = new ArrayList<>();
            EntryStream stream;
            try (InputStream in = file.getInputStream()) {
                stream = new EntryStream(in, context, parser, Clock.system(ZONE), EntryStream.Limits.defaults(), 0, 0, false);
                while (stream.advance()) {
                    if (stream.current() != null) {
                        entries.add(stream.current().toEntity(false));
                    }
                }
            }
            assertEquals(0, stream.skipped(), relative + ": every line must be readable, skipped " + stream.skipReasons());
            assertEquals(0, stream.malformedLines(), relative + ": malformed line");
            assertEquals(0, stream.futureDated(), relative + ": a sample dated in the future");
            assertTrue(entries.size() > 0, relative + " produced no entries");
            samples.add(new Sample(node, relative.substring(relative.indexOf('/') + 1), entries));
        }
        return samples;
    }

    @Test
    @DisplayName("Every sample file parses with its node's parser, and every folder names a seeded node")
    void everySampleParses() throws Exception {
        List<Sample> samples = read();
        assertEquals(new TreeSet<>(NODES.keySet()), new TreeSet<>(samples.stream().map(Sample::node).toList()),
            "every node has at least one sample file");
    }

    @Test
    @DisplayName("The history samples cover 24-30 September 2026, the week the date range filter is shown on")
    void historyCoversTheDocumentedWeek() throws Exception {
        List<LocalDate> dates = new ArrayList<>();
        for (Sample sample : read()) {
            if (sample.file().contains("history")) {
                sample.entries().forEach(e -> dates.add(e.getTimestamp().toLocalDate()));
            }
        }
        assertFalse(dates.isEmpty(), "no *_history.log files found");
        assertEquals(LocalDate.of(2026, 9, 24), dates.stream().min(LocalDate::compareTo).orElseThrow());
        assertEquals(LocalDate.of(2026, 9, 30), dates.stream().max(LocalDate::compareTo).orElseThrow());
    }

    @Test
    @DisplayName("The six history journeys are complete, and each names the channel it came in through")
    void historyJourneysAreComplete() throws Exception {
        Map<String, TreeSet<String>> nodesOf = new TreeMap<>();
        Map<String, TreeSet<String>> channelsOf = new TreeMap<>();
        for (Sample sample : read()) {
            for (LogEntry e : sample.entries()) {
                if (e.getTransactionId() != null && e.getTransactionId().startsWith("TX-NIB-09")) {
                    nodesOf.computeIfAbsent(e.getTransactionId(), k -> new TreeSet<>()).add(sample.node());
                    if (e.getChannel() != null) {
                        channelsOf.computeIfAbsent(e.getTransactionId(), k -> new TreeSet<>()).add(e.getChannel());
                    }
                }
            }
        }
        assertEquals(List.of("TX-NIB-09001", "TX-NIB-09002", "TX-NIB-09003", "TX-NIB-09004", "TX-NIB-09005",
            "TX-NIB-09006"), List.copyOf(nodesOf.keySet()));
        nodesOf.forEach((id, nodes) -> assertTrue(nodes.size() >= 3, id + " is written by " + nodes + ", too few to trace"));

        // The channel is named in the line of the hop the transaction entered through; SUPERAPP comes from the
        // node profile instead, so TX-NIB-09001 is the one journey with no channel written into its lines.
        assertEquals(Map.of(
            "TX-NIB-09002", new TreeSet<>(List.of("USSD")),
            "TX-NIB-09003", new TreeSet<>(List.of("ATM")),
            "TX-NIB-09004", new TreeSet<>(List.of("INTERNET_BANKING")),
            "TX-NIB-09005", new TreeSet<>(List.of("AGENT_BANKING")),
            "TX-NIB-09006", new TreeSet<>(List.of("MOBILE_APP"))), channelsOf);
    }
}
