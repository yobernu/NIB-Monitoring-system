package com.nibbank.monitor.api;

import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** FR-7.3: synthetic data injection is off unless explicitly enabled (production default). */
@TestPropertySource(properties = {
    "nib.features.simulation-enabled=false",
    "spring.datasource.url=jdbc:h2:mem:nosim;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;IGNORECASE=TRUE;NON_KEYWORDS=TIMESTAMP,USER,VALUE"
})
class SimulationDisabledTest extends AbstractIntegrationTest {

    @Test
    void simulationIsDisabled() throws Exception {
        assertEquals(404, statusOf(post("/api/logs/simulate").with(as("emeliya"))));
        assertEquals(0, logRepo.count());
    }
}
