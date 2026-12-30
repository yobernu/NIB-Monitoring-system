package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.HiddenSetting;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.HiddenSettingRepository;
import com.nibbank.monitor.settings.SettingsCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which parameters an administrator has hidden from their own settings page.
 * <p>
 * Thirty-eight parameters is a long page, and most of them are set once when the system is commissioned. An
 * administrator shortens it to the ones they work with; what they hide is theirs alone, so nobody can take a
 * control away from a colleague, and nothing is lost — the <b>Hidden</b> view lists what was put away and brings
 * any of it back.
 * <p>
 * Hiding is a view preference and changes no behaviour: a hidden parameter keeps its value, the services that
 * read it are unaffected, and it still goes back to its default when the defaults are restored. That is also why
 * a change here is an ordinary log line rather than a security-audit entry — unlike
 * {@link SettingsService#update}, nothing about the running system changed.
 */
@Service
public class SettingVisibilityService {

    private static final Logger log = LoggerFactory.getLogger(SettingVisibilityService.class);

    private final HiddenSettingRepository repository;

    public SettingVisibilityService(HiddenSettingRepository repository) {
        this.repository = repository;
    }

    /** The keys this administrator has hidden. Sorted, so the API answer is stable. */
    @Transactional(readOnly = true)
    public Set<String> hiddenFor(String username) {
        Set<String> keys = new TreeSet<>();
        for (String key : repository.findKeysByUsername(username)) {
            // A key left behind by an older release that no longer exists in the catalogue is ignored rather than
            // reported: it hides nothing, and the next save of this administrator's set clears it out.
            if (SettingsCatalog.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * Replaces this administrator's hidden set with {@code keys} — the complete set, not a delta, so the call is
     * idempotent and a page that saves what it is showing can never drift from what is stored.
     *
     * @return the hidden set as it now stands
     * @throws ApiException 400 when a key is not in the catalogue, in which case nothing is changed
     */
    @Transactional
    public Set<String> replace(Collection<String> keys, String username) {
        Set<String> wanted = new LinkedHashSet<>();
        for (String raw : keys == null ? List.<String>of() : keys) {
            String key = raw == null ? "" : raw.trim();
            // Rejects an unknown key with 400 before anything is written.
            wanted.add(SettingsCatalog.get(key).key());
        }

        Set<String> stored = new LinkedHashSet<>(repository.findKeysByUsername(username));

        Set<String> toRemove = new LinkedHashSet<>(stored);
        toRemove.removeAll(wanted);
        if (!toRemove.isEmpty()) {
            repository.deleteByUsernameAndSettingKeyIn(username, toRemove);
        }

        Set<String> toAdd = new LinkedHashSet<>(wanted);
        toAdd.removeAll(stored);
        if (!toAdd.isEmpty()) {
            repository.saveAll(toAdd.stream().map(key -> new HiddenSetting(username, key)).toList());
        }

        if (!toAdd.isEmpty() || !toRemove.isEmpty()) {
            log.info("Settings page visibility changed by={} hidden={} (+{} -{})",
                username, wanted.size(), toAdd.size(), toRemove.size());
        }
        return new TreeSet<>(wanted);
    }

    /** Brings every hidden parameter back for this administrator. */
    @Transactional
    public void showAll(String username) {
        int removed = repository.deleteByUsername(username);
        if (removed > 0) {
            log.info("Settings page visibility cleared by={} ({} parameter(s) shown again)", username, removed);
        }
    }
}
