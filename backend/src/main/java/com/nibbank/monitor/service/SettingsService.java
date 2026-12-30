package com.nibbank.monitor.service;

import com.nibbank.monitor.entity.AppSetting;
import com.nibbank.monitor.exception.ApiException;
import com.nibbank.monitor.repository.AppSettingRepository;
import com.nibbank.monitor.settings.SettingDefinition;
import com.nibbank.monitor.settings.SettingsCatalog;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Run-time configuration owned by the database ({@code app_settings}) and edited by administrators on the
 * settings page. Replaces the operational parameters that used to live in {@code application.yml}.
 *
 * <h2>Where a value comes from</h2>
 * <ol>
 *   <li>the row in {@code app_settings}, if there is one;</li>
 *   <li>otherwise, on the <b>first start only</b>, the matching {@code nib.*} property (so an existing
 *       deployment's environment file and the test profile keep their values), which is then written as that row;</li>
 *   <li>otherwise the catalogue default.</li>
 * </ol>
 * After the first start the database owns the value: changing the environment variable has no further effect, and
 * the settings page is the way to change it.
 *
 * <h2>Reading</h2>
 * Values are cached in memory and re-read on every change, so callers ask for the current value at the moment they
 * need it ({@code settings.integer(KEY)}) instead of capturing it in a constructor. That is what makes a change on
 * the settings page take effect without a restart.
 */
@Service
public class SettingsService {

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);
    private static final Logger securityAudit = LoggerFactory.getLogger("SECURITY_AUDIT");

    private final AppSettingRepository repository;
    private final Environment environment;

    /** Replaced wholesale on every change; readers never see a half-applied update. */
    private volatile Map<String, String> values = Map.of();
    private volatile Map<String, Audit> audit = Map.of();

    /** Who last changed a setting, and when ({@code null} for a value that is still the seeded one). */
    public record Audit(LocalDateTime updatedAt, String updatedBy) {
    }

    /** A setting with its definition, its current value and the last change. */
    public record Current(SettingDefinition definition, String value, Audit audit) {
    }

    public SettingsService(AppSettingRepository repository, Environment environment) {
        this.repository = repository;
        this.environment = environment;
    }

    /** Seeds missing rows from the environment (or the defaults) and fills the cache. Runs once, at start-up. */
    @PostConstruct
    @Transactional
    public void initialise() {
        List<AppSetting> stored = repository.findAll();
        Map<String, AppSetting> byKey = new LinkedHashMap<>();
        for (AppSetting setting : stored) {
            byKey.put(setting.getSettingKey(), setting);
        }
        List<AppSetting> seeded = new ArrayList<>();
        for (SettingDefinition definition : SettingsCatalog.definitions()) {
            if (byKey.containsKey(definition.key())) {
                continue;
            }
            String fromEnvironment = seedValue(definition);
            String value = definition.defaultValue();
            if (fromEnvironment != null && !fromEnvironment.isBlank()) {
                try {
                    value = definition.normalise(fromEnvironment);
                } catch (ApiException e) {
                    log.warn("{} is not a valid value for {}: {} — the default ({}) is used instead",
                        definition.propertyName(), definition.key(), e.getMessage(), definition.defaultValue());
                }
            }
            seeded.add(new AppSetting(definition.key(), value, "SYSTEM"));
        }
        if (!seeded.isEmpty()) {
            repository.saveAll(seeded);
            log.info("Seeded {} run-time setting(s) into app_settings", seeded.size());
        }
        reload();
    }

    /**
     * Refreshes the cache once the surrounding transaction has committed, so a write that is rolled back later
     * can never leave the cache serving a value that is not in the database. Outside a transaction (start-up)
     * it refreshes straight away.
     */
    private void reloadAfterCommit() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            reload();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                reload();
            }
        });
    }

    /**
     * The value a deployment still supplies for this parameter in its configuration or environment file, if any:
     * the property it had before it moved into the database, or the environment variable an earlier release used
     * for it. Read on the first start only.
     */
    private String seedValue(SettingDefinition definition) {
        String value = environment.getProperty(definition.propertyName());
        if (value != null && !value.isBlank()) {
            return value;
        }
        String legacy = SettingsCatalog.legacyEnvironmentName(definition.key());
        return legacy == null ? null : environment.getProperty(legacy);
    }

    /** Re-reads every setting from the database into the cache. */
    public void reload() {
        Map<String, String> fresh = new LinkedHashMap<>();
        Map<String, Audit> freshAudit = new LinkedHashMap<>();
        for (AppSetting setting : repository.findAll()) {
            if (!SettingsCatalog.contains(setting.getSettingKey())) {
                continue; // a key from an older release: kept in the table, ignored here
            }
            fresh.put(setting.getSettingKey(), setting.getSettingValue());
            freshAudit.put(setting.getSettingKey(), new Audit(setting.getUpdatedAt(), setting.getUpdatedBy()));
        }
        this.values = Map.copyOf(fresh);
        this.audit = Map.copyOf(freshAudit);
    }

    // ---------- reading ----------

    /** The raw value of a setting; never null (falls back to the catalogue default). */
    public String text(String key) {
        String value = values.get(key);
        return value != null ? value : SettingsCatalog.get(key).defaultValue();
    }

    public boolean flag(String key) {
        return Boolean.parseBoolean(text(key));
    }

    public int integer(String key) {
        return (int) number(key);
    }

    public long number(String key) {
        try {
            return Long.parseLong(text(key));
        } catch (NumberFormatException e) {
            return Long.parseLong(SettingsCatalog.get(key).defaultValue());
        }
    }

    /** Every setting with its definition and current value, in catalogue order. */
    public List<Current> all() {
        List<Current> result = new ArrayList<>(SettingsCatalog.definitions().size());
        for (SettingDefinition definition : SettingsCatalog.definitions()) {
            result.add(new Current(definition, text(definition.key()), audit.get(definition.key())));
        }
        return result;
    }

    // ---------- writing ----------

    /**
     * Validates and stores a set of changes as one transaction, then refreshes the cache.
     *
     * @return the keys whose value actually changed, in the order they were submitted
     * @throws ApiException 400 when a key is unknown or a value is outside its definition
     */
    @Transactional
    public List<String> update(Map<String, String> submitted, String username) {
        if (submitted == null || submitted.isEmpty()) {
            throw ApiException.badRequest("No settings were submitted");
        }
        Map<String, String> normalised = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : submitted.entrySet()) {
            SettingDefinition definition = SettingsCatalog.get(entry.getKey());
            normalised.put(definition.key(), definition.normalise(entry.getValue()));
        }
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, String> entry : normalised.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            AppSetting setting = repository.findBySettingKey(key).orElseGet(() -> new AppSetting(key, value, username));
            if (setting.getId() != null && Objects.equals(setting.getSettingValue(), value)) {
                continue;
            }
            String previous = setting.getId() == null ? null : setting.getSettingValue();
            setting.setSettingValue(value);
            setting.setUpdatedBy(username);
            repository.save(setting);
            changed.add(key);
            securityAudit.info("SETTING_CHANGED by={} key={} from={} to={}", username, key, previous, value);
        }
        if (!changed.isEmpty()) {
            reloadAfterCommit();
        }
        return changed;
    }

    /** Restores every setting to its catalogue default. */
    @Transactional
    public List<String> resetToDefaults(String username) {
        Map<String, String> defaults = new LinkedHashMap<>();
        for (SettingDefinition definition : SettingsCatalog.definitions()) {
            defaults.put(definition.key(), definition.defaultValue());
        }
        return update(defaults, username);
    }
}
