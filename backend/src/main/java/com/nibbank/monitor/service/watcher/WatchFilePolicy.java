package com.nibbank.monitor.service.watcher;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Which delivered file names are log files, which are still being copied (ignored until renamed), and which are
 * refused. Accepted: {@code .log}, {@code .txt}, {@code .csv}, optionally rotated ({@code .1}, {@code .2026-11-25},
 * {@code .2026-11-25.3}) and optionally gzip-compressed ({@code .gz}).
 */
public final class WatchFilePolicy {

    public enum Kind { IGNORE, PLAIN, GZIP, ARCHIVE_NOT_SUPPORTED, UNSUPPORTED_FILE_TYPE }

    public static final String ARCHIVE_NOT_SUPPORTED = "ARCHIVE_NOT_SUPPORTED";
    public static final String UNSUPPORTED_FILE_TYPE = "UNSUPPORTED_FILE_TYPE";

    private static final Pattern LOG_NAME = Pattern.compile(
        "^.+\\.(?:log|txt|csv)(?:\\.\\d{1,4}|\\.\\d{4}-\\d{2}-\\d{2}(?:[._-]\\d{1,4})?)?$");
    private static final Pattern IN_PROGRESS = Pattern.compile(
        "^(?:\\..*|~\\$.*|.*\\.(?:part|tmp|filepart|crdownload|partial|swp|lock))$");
    private static final Pattern ARCHIVE = Pattern.compile("^.+\\.(?:zip|7z|rar|tar|tgz|tar\\.gz|tar\\.bz2|bz2|xz)$");

    private WatchFilePolicy() {
    }

    public static Kind classify(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (IN_PROGRESS.matcher(name).matches()) {
            return Kind.IGNORE;
        }
        if (ARCHIVE.matcher(name).matches()) {
            return Kind.ARCHIVE_NOT_SUPPORTED;
        }
        if (name.endsWith(".gz")) {
            return LOG_NAME.matcher(name.substring(0, name.length() - 3)).matches() ? Kind.GZIP : Kind.UNSUPPORTED_FILE_TYPE;
        }
        return LOG_NAME.matcher(name).matches() ? Kind.PLAIN : Kind.UNSUPPORTED_FILE_TYPE;
    }

    public static boolean isGzip(String fileName) {
        return fileName != null && fileName.toLowerCase(Locale.ROOT).endsWith(".gz");
    }
}
