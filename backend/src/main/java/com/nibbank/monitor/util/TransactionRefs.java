package com.nibbank.monitor.util;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Transaction identifiers found in Nib Bank telemetry.
 * <ul>
 *   <li><b>T24 FT reference</b> — {@code FT} + 5 digits (yyddd) + 5 alphanumerics, e.g. {@code FT26208HRF1H};
 *       an optional history suffix {@code ;1} is stripped. This is the key shared by WSO2, EthSwitch and T24.</li>
 *   <li><b>Channel reference</b> — {@code TX-…} (3–64 of {@code [A-Za-z0-9_-]}) or {@code TX} + digits, used by the
 *       SuperApp channel and the pipeline self-test.</li>
 * </ul>
 * Both must stand alone: letters or digits directly before or after do not match, so words such as
 * {@code SOFT1}, {@code LEFT26208ABCDE} or {@code FTP} are never mistaken for references.
 */
public final class TransactionRefs {

    private static final Pattern FT = Pattern.compile("(?<![A-Za-z0-9])(FT\\d{5}[A-Z0-9]{5})(?:;\\d+)?(?![A-Za-z0-9])");
    private static final Pattern TX = Pattern.compile("(?<![A-Za-z0-9_-])(TX-[A-Za-z0-9_-]{3,64}|TX\\d{3,})(?![A-Za-z0-9_-])");

    private TransactionRefs() {
    }

    /** First T24 FT reference in the text (case-sensitive, as T24 writes them). */
    public static Optional<String> findFt(String text) {
        return find(FT, text);
    }

    /** First channel {@code TX-…} reference in the text. */
    public static Optional<String> findTx(String text) {
        return find(TX, text);
    }

    /** First reference of either kind; FT references win because they are the cross-system key. */
    public static Optional<String> findAny(String text) {
        Optional<String> ft = findFt(text);
        return ft.isPresent() ? ft : findTx(text);
    }

    /**
     * Reference typed by a person (case-insensitive), normalised to upper case, e.g. "trace ft26208hrf1h".
     */
    public static Optional<String> findInUserText(String text) {
        return text == null ? Optional.empty() : findAny(text.toUpperCase(Locale.ROOT));
    }

    public static boolean isReference(String value) {
        return value != null && (FT.matcher(value).matches() || TX.matcher(value).matches());
    }

    private static Optional<String> find(Pattern pattern, String text) {
        if (text == null || text.isEmpty()) {
            return Optional.empty();
        }
        Matcher m = pattern.matcher(text);
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }
}
