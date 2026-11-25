package com.nibbank.monitor.service.ingestion;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Exact byte offsets — the resume point of a job is a real file position. */
class ByteLineReaderTest {

    private static List<ByteLineReader.Line> read(byte[] bytes, int maxLine) throws IOException {
        ByteLineReader r = new ByteLineReader(new ByteArrayInputStream(bytes), 0, 0, maxLine);
        List<ByteLineReader.Line> lines = new ArrayList<>();
        for (ByteLineReader.Line l; (l = r.next()) != null; ) {
            lines.add(l);
        }
        return lines;
    }

    private static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("LF, CRLF and lone CR end lines; offsets count every byte including terminators")
    void terminators() throws IOException {
        byte[] bytes = utf8("a\nbb\r\nccc\rdddd");
        List<ByteLineReader.Line> lines = read(bytes, 4096);
        assertEquals(List.of("a", "bb", "ccc", "dddd"), lines.stream().map(ByteLineReader.Line::text).toList());
        assertEquals(List.of(2L, 6L, 10L, 14L), lines.stream().map(ByteLineReader.Line::endOffset).toList());
        assertEquals(bytes.length, lines.get(3).endOffset(), "last offset = file size");
        assertEquals(4, lines.get(3).number());
    }

    @Test
    @DisplayName("Multi-byte UTF-8 is counted in bytes, not characters")
    void multibyte() throws IOException {
        byte[] bytes = utf8("ሰላም\nok\n"); // Ge'ez: 3 bytes per character
        List<ByteLineReader.Line> lines = read(bytes, 4096);
        assertEquals("ሰላም", lines.get(0).text());
        assertEquals(10, lines.get(0).endOffset()); // 3 characters x 3 bytes + LF
        assertEquals(bytes.length, lines.get(1).endOffset());
    }

    @Test
    @DisplayName("A UTF-8 BOM at offset 0 is skipped but counted")
    void bom() throws IOException {
        byte[] bytes = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'x', '\n'};
        List<ByteLineReader.Line> lines = read(bytes, 4096);
        assertEquals("x", lines.get(0).text());
        assertEquals(5, lines.get(0).endOffset());
    }

    @Test
    @DisplayName("Empty lines are lines; a trailing newline does not add one")
    void emptyLines() throws IOException {
        assertEquals(List.of("a", "", "b"), read(utf8("a\n\nb\n"), 4096).stream().map(ByteLineReader.Line::text).toList());
        assertTrue(read(new byte[0], 4096).isEmpty());
    }

    @Test
    @DisplayName("Invalid UTF-8 is replaced and reported, never fatal")
    void malformed() throws IOException {
        byte[] bytes = {'a', (byte) 0xC3, '\n', 'b', '\n'};
        ByteLineReader r = new ByteLineReader(new ByteArrayInputStream(bytes));
        ByteLineReader.Line first = r.next();
        assertTrue(first.malformed());
        assertEquals("b", r.next().text());
        assertEquals(1, r.malformedLines());
    }

    @Test
    @DisplayName("Over-long lines are cut at the byte cap; the remainder is consumed so offsets stay exact")
    void lineCap() throws IOException {
        byte[] bytes = utf8("x".repeat(5000) + "\nnext\n");
        List<ByteLineReader.Line> lines = read(bytes, 1024);
        assertEquals(1024, lines.get(0).text().length());
        assertTrue(lines.get(0).truncated());
        assertEquals(5001, lines.get(0).endOffset());
        assertEquals("next", lines.get(1).text());
    }

    @Test
    @DisplayName("Resume: offsets and line numbers continue from the committed position")
    void resumeContinuesNumbering() throws IOException {
        ByteLineReader r = new ByteLineReader(new ByteArrayInputStream(utf8("c\n")), 100, 7, 4096);
        ByteLineReader.Line l = r.next();
        assertEquals(8, l.number());
        assertEquals(102, l.endOffset());
    }

    @Test
    @DisplayName("CRLF split across read buffers is one terminator")
    void crlfAcrossBuffers() throws IOException {
        byte[] bytes = utf8("a".repeat(64 * 1024 - 1) + "\r\nb");
        InputStream in = new ByteArrayInputStream(bytes);
        List<ByteLineReader.Line> lines = read(in.readAllBytes(), 128 * 1024);
        assertEquals(2, lines.size());
        assertEquals("b", lines.get(1).text());
        assertEquals(bytes.length, lines.get(1).endOffset());
    }
}
