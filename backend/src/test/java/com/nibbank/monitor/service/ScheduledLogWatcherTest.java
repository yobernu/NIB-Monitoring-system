package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.ServerNode;
import com.nibbank.monitor.repository.ServerNodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** FR-1.1 directory watcher behaviour on a real temporary directory. */
class ScheduledLogWatcherTest {

    @TempDir Path incoming;

    private LogIngestionService ingestion;
    private ServerNodeRepository nodes;

    @BeforeEach
    void setUp() {
        ingestion = mock(LogIngestionService.class);
        nodes = mock(ServerNodeRepository.class);
        when(ingestion.ingestFile(any(), any(), any(), anyBoolean())).thenReturn(3);
        ServerNode wso2 = new ServerNode("nib-wso2-esb01", "WSO2", "10.10.20.15", "PRODUCTION", "ONLINE", "ESB", "XML_BRACKETED", "");
        when(nodes.findByName("nib-wso2-esb01")).thenReturn(Optional.of(wso2));
    }

    private ScheduledLogWatcher watcher(long minAgeMs) {
        return new ScheduledLogWatcher(ingestion, nodes, List.of(incoming.toString()), minAgeMs);
    }

    private Path oldFile(Path p, String content) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
        assertTrue(p.toFile().setLastModified(System.currentTimeMillis() - 60_000));
        return p;
    }

    @Test
    void ingestsServerFolderFileAndArchivesIt() throws Exception {
        Path f = oldFile(incoming.resolve("nib-wso2-esb01/wso2carbon.log"), "[x] [INFO] [nib-wso2-esb01] [S] ok\n");
        watcher(2000).scanDirectory(incoming.toFile());

        verify(ingestion).ingestFile(any(File.class), eq("XML_BRACKETED"), eq("nib-wso2-esb01"), eq(true));
        assertFalse(Files.exists(f), "source file must be moved");
        File[] archived = incoming.resolve("processed").toFile().listFiles();
        assertNotNull(archived);
        assertEquals(1, archived.length);
        assertTrue(archived[0].getName().endsWith("_wso2carbon.log"));
    }

    @Test
    void flatFileServerIsDetectedFromName() throws Exception {
        oldFile(incoming.resolve("t24_eod.log"), "2026-10-01 10:00:00 [INFO] nib-t24-core01 Core: ok\n");
        watcher(2000).scanDirectory(incoming.toFile());
        verify(ingestion).ingestFile(any(File.class), eq("STANDARD"), eq("nib-t24-core01"), eq(true));
    }

    @Test
    void fileStillBeingWrittenIsSkipped() throws Exception {
        Path f = incoming.resolve("superapp_live.log");
        Files.writeString(f, "partial line");
        watcher(60_000).scanDirectory(incoming.toFile());
        verifyNoInteractions(ingestion);
        assertTrue(Files.exists(f), "file must stay in place until it is stable");
    }

    @Test
    void unregisteredServerFolderIsIgnored() throws Exception {
        Path f = oldFile(incoming.resolve("rogue-node/evil.log"), "x\n");
        watcher(2000).scanDirectory(incoming.toFile());
        verify(ingestion, never()).ingestFile(any(), any(), eq("rogue-node"), anyBoolean());
        assertTrue(Files.exists(f));
    }

    @Test
    void nonLogAndEmptyFilesAreIgnored() throws Exception {
        oldFile(incoming.resolve("readme.md"), "not a log");
        oldFile(incoming.resolve("empty.log"), "");
        watcher(2000).scanDirectory(incoming.toFile());
        verifyNoInteractions(ingestion);
    }
}
