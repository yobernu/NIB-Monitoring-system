package com.nibbank.monitor.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;

class ProductionSafetyValidatorTest {

    private static final String STRONG_JWT = "nWe2Y7E7e5L9pR19OdIdFBe3d36CENsdp2nouuDU0pcHfdscreRo1GPmAMhK3C71ew6GFSCJdk4SiTCBvBVWPQ==";
    private static final String STRONG_AES = "0f1e2d3c4b5a69788796a5b4c3d2e1f00f1e2d3c4b5a69788796a5b4c3d2e1f0";

    private MockEnvironment prodEnv(String jwt, String aes) {
        return new MockEnvironment()
            .withProperty("nib.security.jwt.secret", jwt)
            .withProperty("nib.security.aes.master-key", aes)
            .withProperty("springdoc.api-docs.enabled", "false")
            .withProperty("springdoc.swagger-ui.enabled", "false");
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("Synthetic transaction simulation is refused in production, allowed for UAT")
    void simulationOnlyOutsideProduction() {
        var prod = prodEnv(STRONG_JWT, STRONG_AES).withProperty("nib.features.simulation-enabled", "true");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(prod).validate());
        assertTrue(e.getMessage().contains("simulation"));
        var uat = prodEnv(STRONG_JWT, STRONG_AES).withProperty("nib.features.simulation-enabled", "true");
        uat.setActiveProfiles("prod", "uat");
        assertDoesNotThrow(() -> new ProductionSafetyValidator(uat).validate());
    }

    @org.junit.jupiter.api.Test
    @org.junit.jupiter.api.DisplayName("API documentation is refused in production (also when the property is missing) and allowed with uat")
    void apiDocumentationOnlyWithUatProfile() {
        var enabled = prodEnv(STRONG_JWT, STRONG_AES).withProperty("springdoc.swagger-ui.enabled", "true");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(enabled).validate());
        assertTrue(e.getMessage().contains("springdoc"));

        var missing = new MockEnvironment().withProperty("nib.security.jwt.secret", STRONG_JWT).withProperty("nib.security.aes.master-key", STRONG_AES);
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(missing).validate(),
            "springdoc defaults to enabled when unconfigured");

        var uat = prodEnv(STRONG_JWT, STRONG_AES).withProperty("springdoc.api-docs.enabled", "true").withProperty("springdoc.swagger-ui.enabled", "true");
        uat.setActiveProfiles("prod", "uat");
        assertDoesNotThrow(() -> new ProductionSafetyValidator(uat).validate());
    }

    @Test
    void productionWithDevelopmentSecretsRefusesToStart() {
        var env = prodEnv(ProductionSafetyValidator.DEV_JWT_SECRET, STRONG_AES);
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(env).validate());

        var env2 = prodEnv(STRONG_JWT, ProductionSafetyValidator.DEV_AES_KEY);
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(env2).validate());
    }

    @Test
    void productionWithDemoSeedingRefusesToStart() {
        var env = prodEnv(STRONG_JWT, STRONG_AES).withProperty("nib.bootstrap.seed-demo-users", "true");
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(env).validate());
    }

    @Test
    void productionRefusesSchemaMutationOutsideFlyway() {
        for (String mode : new String[] {"update", "create", "create-drop"}) {
            var env = prodEnv(STRONG_JWT, STRONG_AES).withProperty("spring.jpa.hibernate.ddl-auto", mode);
            IllegalStateException e = assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(env).validate(), mode);
            assertTrue(e.getMessage().contains("ddl-auto"));
        }
        var clean = prodEnv(STRONG_JWT, STRONG_AES).withProperty("spring.flyway.clean-disabled", "false");
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(clean).validate());
        assertDoesNotThrow(() -> new ProductionSafetyValidator(
            prodEnv(STRONG_JWT, STRONG_AES).withProperty("spring.jpa.hibernate.ddl-auto", "validate")).validate());
    }

    @Test
    void productionWithOwnSecretsStarts() {
        assertDoesNotThrow(() -> new ProductionSafetyValidator(prodEnv(STRONG_JWT, STRONG_AES)).validate());
    }

    @Test
    void malformedKeyMaterialIsRejectedInEveryProfile() {
        var shortAes = prodEnv(STRONG_JWT, "abcd");
        shortAes.setActiveProfiles("dev");
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(shortAes).validate());
        var shortJwt = prodEnv("c2hvcnQ=", STRONG_AES);
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(shortJwt).validate());
        var notBase64 = prodEnv("not base64 !!", STRONG_AES);
        assertThrows(IllegalStateException.class, () -> new ProductionSafetyValidator(notBase64).validate());
    }

    @Test
    void developmentProfileIsAllowedDevSecrets() {
        var env = prodEnv(ProductionSafetyValidator.DEV_JWT_SECRET, ProductionSafetyValidator.DEV_AES_KEY);
        env.setActiveProfiles("dev");
        assertDoesNotThrow(() -> new ProductionSafetyValidator(env).validate());
    }
}
