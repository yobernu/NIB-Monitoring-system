package com.nibbank.monitor.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.EnvironmentAware;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Refuses to start a non-development deployment with development secrets or demo features.
 * Any profile other than {@code dev} / {@code test} is treated as production.
 * Runs as a {@link BeanFactoryPostProcessor} so it fails before any data source or other bean is created.
 */
@Component
public class ProductionSafetyValidator implements BeanFactoryPostProcessor, EnvironmentAware {

    private static final Logger log = LoggerFactory.getLogger(ProductionSafetyValidator.class);

    /** Publicly known values shipped in application-dev.yml — must never protect real data. */
    static final String DEV_JWT_SECRET = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
    static final String DEV_AES_KEY = "6e69622d62616e6b2d7365637572652d6b65792d323032362d61657332353621";

    private Environment env;

    public ProductionSafetyValidator() {
    }

    ProductionSafetyValidator(Environment env) {
        this.env = env;
    }

    @Override
    public void setEnvironment(Environment environment) {
        this.env = environment;
    }

    @Override
    public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
        validate();
    }

    void validate() {
        validateSecretFormats();
        if (env.acceptsProfiles(Profiles.of("dev", "test"))) {
            log.warn("Running with a development profile {} — demo data and development secrets may be active. NEVER use this profile in production.",
                List.of(env.getActiveProfiles()));
            return;
        }
        List<String> problems = new ArrayList<>();
        if (DEV_JWT_SECRET.equalsIgnoreCase(env.getProperty("nib.security.jwt.secret", "").trim())) {
            problems.add("NIB_JWT_SECRET is the public development value");
        }
        if (DEV_AES_KEY.equalsIgnoreCase(env.getProperty("nib.security.aes.master-key", "").trim())) {
            problems.add("NIB_AES_MASTER_KEY is the public development value");
        }
        if (env.getProperty("nib.bootstrap.seed-demo-users", Boolean.class, false)) {
            problems.add("nib.bootstrap.seed-demo-users must be false outside dev/test");
        }
        if (env.getProperty("nib.bootstrap.seed-sample-logs", Boolean.class, false)) {
            problems.add("nib.bootstrap.seed-sample-logs must be false outside dev/test");
        }
        // The schema belongs to Flyway: Hibernate may only validate it, and nobody may wipe it
        String ddlAuto = env.getProperty("spring.jpa.hibernate.ddl-auto", "validate").trim().toLowerCase(java.util.Locale.ROOT);
        if (!ddlAuto.equals("validate") && !ddlAuto.equals("none")) {
            problems.add("spring.jpa.hibernate.ddl-auto must be 'validate' (schema changes go through Flyway migrations), not '" + ddlAuto + "'");
        }
        if (!env.getProperty("spring.flyway.clean-disabled", Boolean.class, true)) {
            problems.add("spring.flyway.clean-disabled must stay true (flyway clean drops every table)");
        }
        // springdoc publishes the full API map when its properties are absent, so "missing" counts as enabled
        boolean apiDocs = env.getProperty("springdoc.api-docs.enabled", Boolean.class, true)
            || env.getProperty("springdoc.swagger-ui.enabled", Boolean.class, true);
        if (apiDocs && !env.acceptsProfiles(Profiles.of("uat"))) {
            problems.add("API documentation (springdoc) must be disabled in production; it is allowed only with the uat profile");
        }
        // Synthetic transactions must never mix with production telemetry
        if (env.getProperty("nib.features.simulation-enabled", Boolean.class, false) && !env.acceptsProfiles(Profiles.of("uat"))) {
            problems.add("nib.features.simulation-enabled must be false in production (synthetic data); allowed only with the uat profile");
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("Unsafe production configuration: " + String.join("; ", problems));
        }
    }

    /** Key material format checks (all profiles), performed before any connection is opened. */
    private void validateSecretFormats() {
        String aes = env.getProperty("nib.security.aes.master-key", "").trim();
        if (!aes.matches("[0-9a-fA-F]{64}")) {
            throw new IllegalStateException("NIB_AES_MASTER_KEY must be exactly 64 hexadecimal characters (256-bit key); generate with: openssl rand -hex 32");
        }
        String jwt = env.getProperty("nib.security.jwt.secret", "").trim();
        byte[] decoded;
        try {
            decoded = java.util.Base64.getDecoder().decode(jwt);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("NIB_JWT_SECRET must be Base64-encoded; generate with: openssl rand -base64 64");
        }
        if (decoded.length < 48) {
            throw new IllegalStateException("NIB_JWT_SECRET must decode to at least 48 bytes (384 bits); generate with: openssl rand -base64 64");
        }
    }
}
