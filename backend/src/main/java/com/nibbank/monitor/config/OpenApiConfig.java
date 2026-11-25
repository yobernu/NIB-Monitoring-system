package com.nibbank.monitor.config;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Contact;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.info.License;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;
import org.springframework.context.annotation.Configuration;

/**
 * Global OpenAPI 3.0 / Swagger configuration for NiB Monitor.
 * <p>
 * Configures the interactive documentation UI accessible at {@code /api/docs},
 * sets up JWT Bearer authentication globally for protected endpoints,
 * and provides enterprise contextual metadata for Nib International Bank.
 */
@Configuration
@OpenAPIDefinition(
    info = @Info(
        title = "Nib International Bank — Enterprise Log Monitoring & Transaction Correlation System API",
        version = "2.6.0-PROD",
        description = """
            ### Overview
            NiB Monitor is a high-throughput, enterprise-grade Centralized Log Telemetry and
            Multi-Hop Transaction Correlation platform engineered for **Nib International Bank (S.C.)**, Ethiopia.

            ### Monitored Core Banking Topology
            1. **nib-superapp-srv01** (10.10.10.21) — SuperApp Channel API Gateway (Pipe-Delimited NLog)
            2. **nib-wso2-esb01** (10.10.20.15) — Enterprise Service Bus (XML / ISO 20022 Bracketed)
            3. **nib-ethswitch-gw01** (10.10.40.12) — EthSwitch IPS Gateway (XML / ISO 20022 Bracketed)
            4. **nib-t24-core01** (10.10.30.50) — Temenos T24 Core Banking Ledger (Standard Structured Text)

            ### Security & Authentication
            - Protected endpoints require an **HTTP Bearer JWT token** in the `Authorization` header (`Bearer <token>`).
            - Obtain a token via `POST /api/auth/login`.
            - Dynamic Role-Based Access Control (RBAC) enforces granular permissions:
              `LOGS_VIEW`, `LOGS_EXPORT`, `SERVERS_MANAGE`, `PII_DECRYPT`, `ALERTS_MANAGE`, `CHAT_ACCESS`.
            - Masked customer PII (phone and bank account numbers) requires authorized unmasking with audited justification.
            """,
        contact = @Contact(
            name = "Nib Bank IT & Cyber Security Operations",
            email = "operations@nibbank.et",
            url = "https://www.nibbank.com.et"
        ),
        license = @License(
            name = "Proprietary — Nib International Bank (S.C.) All Rights Reserved"
        )
    ),
    security = @SecurityRequirement(name = "bearerAuth"),
    servers = {
        @Server(url = "http://localhost:8080", description = "Backend Server (Direct)"),
        @Server(url = "http://localhost:5174", description = "Vite Development Proxy")
    }
)
@SecurityScheme(
    name = "bearerAuth",
    type = SecuritySchemeType.HTTP,
    scheme = "bearer",
    bearerFormat = "JWT",
    description = "Authenticate with staff username and password at POST /api/auth/login, then copy the returned JWT token here."
)
public class OpenApiConfig {
}
