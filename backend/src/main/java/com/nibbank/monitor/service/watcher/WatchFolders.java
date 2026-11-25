package com.nibbank.monitor.service.watcher;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;

/**
 * The configured watch folders ({@code nib.log.watcher.directories}) and the limits applied to delivered files.
 */
@Component
public class WatchFolders {

    private final List<WatchFolderLayout> layouts;
    private final long maxFileBytes;
    private final int maxGzipRatio;

    public WatchFolders(@Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> directories,
                        @Value("${nib.log.watcher.max-file-bytes:5368709120}") long maxFileBytes,
                        @Value("${nib.log.watcher.gzip-max-ratio:200}") int maxGzipRatio) {
        this.layouts = directories.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct()
            .map(d -> new WatchFolderLayout(Path.of(d))).toList();
        this.maxFileBytes = maxFileBytes;
        this.maxGzipRatio = maxGzipRatio;
    }

    public List<WatchFolderLayout> layouts() {
        return layouts;
    }

    public long maxFileBytes() {
        return maxFileBytes;
    }

    public int maxGzipRatio() {
        return maxGzipRatio;
    }
}
