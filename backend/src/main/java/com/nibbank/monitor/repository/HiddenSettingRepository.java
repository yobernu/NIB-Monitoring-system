package com.nibbank.monitor.repository;

import com.nibbank.monitor.entity.HiddenSetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** The parameters each administrator has hidden from their own settings page ({@link HiddenSetting}). */
public interface HiddenSettingRepository extends JpaRepository<HiddenSetting, Long> {

    List<HiddenSetting> findByUsername(String username);

    @Query("SELECT h.settingKey FROM HiddenSetting h WHERE h.username = :username")
    List<String> findKeysByUsername(@Param("username") String username);

    @Modifying
    @Query("DELETE FROM HiddenSetting h WHERE h.username = :username")
    int deleteByUsername(@Param("username") String username);

    @Modifying
    @Query("DELETE FROM HiddenSetting h WHERE h.username = :username AND h.settingKey IN :keys")
    int deleteByUsernameAndSettingKeyIn(@Param("username") String username, @Param("keys") Collection<String> keys);
}
