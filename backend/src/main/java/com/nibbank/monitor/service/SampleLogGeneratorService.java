package com.nibbank.monitor.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Lays the demo telemetry out in the ingestion directory, one folder per node, so the development profile has
 * something to show before any real file arrives.
 * <p>
 * The content itself lives in files under {@code src/main/resources/sample-logs/<node>/*.log} (see the README
 * there), not in this class: sample data is data, and keeping it in files means it can be read, corrected and
 * extended — a new node folder, another day of history — without touching Java. The files are packaged into the
 * JAR, so this works from a build as well as from the source tree.
 */
@Service
public class SampleLogGeneratorService {

    private static final Logger log = LoggerFactory.getLogger(SampleLogGeneratorService.class);

    /** Every {@code .log} file one level below the sample folder; the folder it sits in names its node. */
    private static final String PATTERN = "classpath*:sample-logs/*/*.log";
    private static final String ROOT = "sample-logs/";

    @Value("${nib.log.ingestion.directory:./data/logs}")
    private String baseLogDir;

    public void generateSampleLogFiles() {
        Path baseDir = new File(baseLogDir).toPath();
        int copied = 0;
        try {
            Resource[] samples = new PathMatchingResourcePatternResolver().getResources(PATTERN);
            for (Resource sample : samples) {
                copied += copy(sample, baseDir) ? 1 : 0;
            }
        } catch (IOException e) {
            log.error("Failed to lay out the sample log files", e);
            return;
        }
        if (copied == 0) {
            log.warn("No sample log files found on the classpath under {} — nothing to ingest", ROOT);
            return;
        }
        log.info("{} sample log file(s) written to {}", copied, baseDir.toAbsolutePath());
    }

    /** Copies one sample into {@code <baseDir>/<node>/<file>}, overwriting an earlier copy of the same sample. */
    private boolean copy(Resource sample, Path baseDir) {
        String relative = relativePath(sample);
        if (relative == null) {
            log.warn("Skipped a sample log file outside the expected <node>/<file>.log layout: {}", sample);
            return false;
        }
        Path target = baseDir.resolve(relative).normalize();
        if (!target.startsWith(baseDir.normalize())) {
            log.warn("Skipped a sample log file that would be written outside the ingestion directory: {}", relative);
            return false;
        }
        try (InputStream in = sample.getInputStream()) {
            Files.createDirectories(target.getParent());
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            log.error("Failed to write the sample log file {}", relative, e);
            return false;
        }
    }

    /** {@code <node>/<file>.log}, read from the resource's own location so it works inside a JAR too. */
    private String relativePath(Resource sample) {
        String location;
        try {
            location = sample.getURL().toString();
        } catch (IOException e) {
            return null;
        }
        int at = location.lastIndexOf(ROOT);
        if (at < 0) {
            return null;
        }
        String relative = location.substring(at + ROOT.length());
        return relative.indexOf('/') > 0 && !relative.contains("..") ? relative : null;
    }
}
