package com.nibbank.monitor.service.ingestion;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Reads UTF-8 lines from a byte stream and knows the exact byte offset after every line, so the resume point of a
 * job is a real file position (not an estimate from decoded characters).
 * <ul>
 *   <li>Line ends: LF, CRLF and a lone CR; the terminator is not part of the text.</li>
 *   <li>A UTF-8 byte-order mark at offset 0 is skipped (its bytes still count).</li>
 *   <li>Invalid UTF-8 is decoded with U+FFFD and the line is reported as malformed.</li>
 *   <li>A physical line longer than {@code maxLineBytes} keeps its first {@code maxLineBytes} bytes and is reported
 *       as truncated; the rest is consumed, so offsets stay exact and memory stays bounded.</li>
 * </ul>
 * Not thread-safe. The caller owns (and closes) the stream.
 */
public final class ByteLineReader {

    public static final int DEFAULT_MAX_LINE_BYTES = 1 << 20;
    private static final int BUFFER = 64 * 1024;

    /**
     * @param number    1-based physical line number within the file
     * @param endOffset byte offset just after the line and its terminator
     */
    public record Line(String text, long number, long endOffset, boolean truncated, boolean malformed) {
    }

    private final InputStream in;
    private final int maxLineBytes;
    private final byte[] buf = new byte[BUFFER];
    private final CharsetDecoder strict = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT);
    private int pos;
    private int limit;
    private boolean eof;
    private byte[] line = new byte[256];
    private long offset;
    private long lineNumber;
    private long malformedLines;
    private boolean atFileStart;

    /**
     * @param in          positioned at {@code startOffset}
     * @param startOffset byte offset of {@code in}'s first byte within the file
     * @param startLine   physical lines before {@code startOffset}
     */
    public ByteLineReader(InputStream in, long startOffset, long startLine, int maxLineBytes) {
        this.in = in;
        this.offset = startOffset;
        this.lineNumber = startLine;
        this.maxLineBytes = Math.max(1024, maxLineBytes);
        this.atFileStart = startOffset == 0;
    }

    public ByteLineReader(InputStream in) {
        this(in, 0, 0, DEFAULT_MAX_LINE_BYTES);
    }

    /** Next line, or null at the end of the stream. */
    public Line next() throws IOException {
        int len = 0;
        boolean truncated = false;
        boolean any = false;
        while (true) {
            if (pos >= limit && !fill()) {
                break;
            }
            if (atFileStart) {
                atFileStart = false;
                if (skipBom()) {
                    continue;
                }
            }
            any = true;
            byte b = buf[pos++];
            offset++;
            if (b == '\n') {
                return emit(len, truncated);
            }
            if (b == '\r') {
                if (pos < limit || fill()) {
                    if (buf[pos] == '\n') {
                        pos++;
                        offset++;
                    }
                }
                return emit(len, truncated);
            }
            if (len < maxLineBytes) {
                if (len == line.length) {
                    line = Arrays.copyOf(line, Math.min(maxLineBytes, line.length * 2));
                }
                line[len++] = b;
            } else {
                truncated = true;
            }
        }
        return any ? emit(len, truncated) : null;
    }

    /** Byte offset after the last line returned. */
    public long offset() {
        return offset;
    }

    /** Physical lines returned so far (including those before the start offset). */
    public long lineNumber() {
        return lineNumber;
    }

    public long malformedLines() {
        return malformedLines;
    }

    private Line emit(int len, boolean truncated) {
        lineNumber++;
        String text;
        boolean malformed = false;
        try {
            text = strict.decode(ByteBuffer.wrap(line, 0, len)).toString();
        } catch (CharacterCodingException e) {
            text = new String(line, 0, len, StandardCharsets.UTF_8);
            malformed = !truncated || !onlyTrailingSequenceCut(len);
        }
        if (malformed) {
            malformedLines++;
        }
        if (line.length > 64 * 1024) {
            line = new byte[256]; // do not keep a huge buffer after one long line
        }
        return new Line(text, lineNumber, offset, truncated, malformed);
    }

    /** A line cut at the byte limit may end in the middle of a multi-byte character; that is not bad input. */
    private boolean onlyTrailingSequenceCut(int len) {
        int start = len;
        for (int i = 1; i <= 3 && len - i >= 0; i++) {
            if ((line[len - i] & 0xC0) != 0x80) {
                start = len - i;
                break;
            }
        }
        try {
            strict.decode(ByteBuffer.wrap(line, 0, start));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    private boolean skipBom() throws IOException {
        while (limit - pos < 3 && !eof) {
            if (pos > 0) {
                System.arraycopy(buf, pos, buf, 0, limit - pos);
                limit -= pos;
                pos = 0;
            }
            int n = in.read(buf, limit, buf.length - limit);
            if (n < 0) {
                eof = true;
            } else {
                limit += n;
            }
        }
        if (limit - pos >= 3 && (buf[pos] & 0xFF) == 0xEF && (buf[pos + 1] & 0xFF) == 0xBB && (buf[pos + 2] & 0xFF) == 0xBF) {
            pos += 3;
            offset += 3;
            return true;
        }
        return false;
    }

    private boolean fill() throws IOException {
        if (eof) {
            return false;
        }
        int n;
        do {
            n = in.read(buf, 0, buf.length);
        } while (n == 0);
        if (n < 0) {
            eof = true;
            pos = 0;
            limit = 0;
            return false;
        }
        pos = 0;
        limit = n;
        return true;
    }
}
