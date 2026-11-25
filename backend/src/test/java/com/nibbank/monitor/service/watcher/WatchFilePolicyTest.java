package com.nibbank.monitor.service.watcher;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which delivered names are logs, which are still being copied, which are refused. */
class WatchFilePolicyTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "app.log,PLAIN", "APP.LOG,PLAIN", "export.csv,PLAIN", "notes.txt,PLAIN",
        "app.log.1,PLAIN", "app.log.2026-11-25,PLAIN", "app.log.2026-11-25.3,PLAIN", "2026-11-25.log,PLAIN",
        "app.log.gz,GZIP", "app.log.1.gz,GZIP", "wso2carbon.log.2026-11-24.gz,GZIP",
        "app.log.part,IGNORE", "app.log.tmp,IGNORE", ".app.log,IGNORE", "~$draft.log,IGNORE", "big.log.filepart,IGNORE",
        "app.log.crdownload,IGNORE",
        "logs.zip,ARCHIVE_NOT_SUPPORTED", "logs.tar.gz,ARCHIVE_NOT_SUPPORTED", "logs.tgz,ARCHIVE_NOT_SUPPORTED", "x.7z,ARCHIVE_NOT_SUPPORTED",
        "report.xlsx,UNSUPPORTED_FILE_TYPE", "image.png.gz,UNSUPPORTED_FILE_TYPE", "app.log.old,UNSUPPORTED_FILE_TYPE"
    })
    void classify(String name, WatchFilePolicy.Kind expected) {
        assertEquals(expected, WatchFilePolicy.classify(name));
    }
}
