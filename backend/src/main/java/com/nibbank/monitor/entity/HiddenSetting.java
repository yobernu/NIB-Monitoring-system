package com.nibbank.monitor.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * One parameter one administrator has hidden from their own settings page.
 * <p>
 * This is a view preference, not configuration: hiding a parameter changes nothing about how the monitor behaves
 * and nothing about what the parameter is worth — the value goes on being used, and the services that read it do
 * not know the difference. It is here rather than in the browser so that an administrator's page is the same from
 * the NOC floor as from their desk, and so that a cleared cache does not bring 38 parameters back.
 * <p>
 * Rows are per administrator ({@code username}), so no administrator can take a control away from a colleague.
 * A hidden parameter is always one click from coming back: the page's <b>Hidden</b> view lists them.
 */
@Entity
@Table(name = "app_settings_hidden", indexes = {
    // Unique so hiding the same parameter twice cannot double up; its leftmost column also serves the
    // "everything this administrator hid" read, which is the only query made of this table.
    @Index(name = "idx_app_settings_hidden_user_key", columnList = "username, setting_key", unique = true)
})
public class HiddenSetting {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The administrator whose page this hides the parameter from; never anyone else's. */
    @Column(name = "username", nullable = false, length = 50)
    private String username;

    /** A key of {@link com.nibbank.monitor.settings.SettingsCatalog}; a key it does not know is never stored. */
    @Column(name = "setting_key", nullable = false, length = 120)
    private String settingKey;

    @Column(name = "hidden_at", nullable = false)
    private LocalDateTime hiddenAt;

    public HiddenSetting() {
    }

    public HiddenSetting(String username, String settingKey) {
        this.username = username;
        this.settingKey = settingKey;
    }

    @PrePersist
    void touch() {
        if (this.hiddenAt == null) {
            this.hiddenAt = LocalDateTime.now();
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getSettingKey() {
        return settingKey;
    }

    public void setSettingKey(String settingKey) {
        this.settingKey = settingKey;
    }

    public LocalDateTime getHiddenAt() {
        return hiddenAt;
    }

    public void setHiddenAt(LocalDateTime hiddenAt) {
        this.hiddenAt = hiddenAt;
    }
}
