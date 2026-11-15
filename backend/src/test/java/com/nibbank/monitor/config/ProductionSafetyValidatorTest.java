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
            .withProperty("nib.security.aes.master-key", aes);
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
