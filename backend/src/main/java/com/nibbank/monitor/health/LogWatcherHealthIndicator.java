package com.nibbank.monitor.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code logWatcher}: every configured incoming folder exists, is readable, and its processed/processing
 * folders are writable (otherwise dropped log files would silently pile up).
 */
@Component("logWatcher")
public class LogWatcherHealthIndicator implements HealthIndicator {

    private final List<Path> directories;

    public LogWatcherHealthIndicator(@Value("${nib.log.watcher.directories:./data/logs/watch/incoming}") List<String> directories) {
        this.directories = directories.stream().map(String::trim).filter(s -> !s.isEmpty()).distinct()
            .map(s -> Paths.get(s).toAbsolutePath().normalize()).toList();
    }

    @Override
    public Health health() {
        Map<String, String> state = new LinkedHashMap<>();
        boolean ok = true;
        for (Path dir : directories) {
            String problem = check(dir);
            state.put(dir.toString(), problem == null ? "ok" : problem);
            ok &= problem == null;
        }
        return (ok ? Health.up() : Health.down()).withDetail("directories", state).build();
    }

    private static String check(Path dir) {
        if (!Files.isDirectory(dir)) {
            return "missing";
        }
        if (!Files.isReadable(dir) || !Files.isWritable(dir)) {
            return "not readable/writable by the service account";
        }
        for (String sub : List.of("processed", "processing")) {
            Path p = dir.resolve(sub);
            if (Files.exists(p) && !Files.isWritable(p)) {
                return sub + "/ not writable";
            }
        }
        return null;
    }
}
