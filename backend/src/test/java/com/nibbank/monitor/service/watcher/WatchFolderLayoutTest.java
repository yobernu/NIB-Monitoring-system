package com.nibbank.monitor.service.watcher;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which deliveries the watcher takes as declared archives (the node's {@code history} folder). */
class WatchFolderLayoutTest {

    @Test
    @DisplayName("A history folder below the node's own folder marks the delivery as an archive")
    void historyFolderUnderTheNode() {
        assertTrue(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/history/2026-09.log"));
        assertTrue(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/history/september/week-1.log"),
            "sub-folders of the archive are still the archive");
        assertTrue(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/2026/history/old.log"),
            "anywhere below the node folder");
        assertTrue(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/HISTORY/old.log"), "case is ignored");
    }

    @Test
    @DisplayName("Everything else is an ordinary delivery, classified entry by entry on arrival")
    void ordinaryDeliveries() {
        assertFalse(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/t24_trans.log"));
        assertFalse(WatchFolderLayout.isHistoryDelivery("t24_trans.log"), "a flat file");
        assertFalse(WatchFolderLayout.isHistoryDelivery("nib-t24-core01/history.log"),
            "a file called history is a file, not a folder");
        assertFalse(WatchFolderLayout.isHistoryDelivery("history/old.log"),
            "the first segment names the node, so a node called history keeps its own meaning");
        assertFalse(WatchFolderLayout.isHistoryDelivery(null));
    }
}
