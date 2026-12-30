package com.nibbank.monitor.service.watcher;

import com.nibbank.monitor.service.SettingsService;
import com.nibbank.monitor.settings.SettingKeys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;

/**
 * The watched directories — a deployment setting ({@code nib.log.watcher.directories}: they are part of the host,
 * and the folder layout is created on them at start-up) — and the size limits applied to delivered files, which
 * administrators change on the settings page.
 */
@Component
public class WatchFolders {

    private final List<WatchFolderLayout> layouts;
    private final LongSupplier maxFileBytes;
    private final IntSupplier maxGzipRatio;

    @Autowired
    public WatchFolders(@Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> directories,
                        SettingsService settings) {
        this(directories,
            () -> settings.number(SettingKeys.WATCHER_MAX_FILE_BYTES),
            () -> settings.integer(SettingKeys.WATCHER_GZIP_MAX_RATIO));
    }

    /** Fixed limits (tests). */
    public WatchFolders(List<String> directories, long maxFileBytes, int maxGzipRatio) {
        this(directories, () -> maxFileBytes, () -> maxGzipRatio);
    }

    private WatchFolders(List<String> directories, LongSupplier maxFileBytes, IntSupplier maxGzipRatio) {
        this.layouts = directories.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct()
            .map(d -> new WatchFolderLayout(Path.of(d))).toList();
        this.maxFileBytes = maxFileBytes;
        this.maxGzipRatio = maxGzipRatio;
    }

    public List<WatchFolderLayout> layouts() {
        return layouts;
    }

    /** Largest delivered file accepted right now (settings page). */
    public long maxFileBytes() {
        return maxFileBytes.getAsLong();
    }

    /** Largest decompression ratio a .gz delivery may have right now (settings page). */
    public int maxGzipRatio() {
        return maxGzipRatio.getAsInt();
    }
}
