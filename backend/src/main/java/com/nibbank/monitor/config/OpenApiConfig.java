package com.nibbank.monitor.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI description served at {@code /v3/api-docs} (Swagger UI at {@code /docs}) when the dev or uat
 * profile enables springdoc. The version is the build's version; the server URL is taken from the request,
 * so "Try it out" always targets the instance being viewed.
 */
@Configuration
@ConditionalOnProperty(name = "springdoc.api-docs.enabled", havingValue = "true")
public class OpenApiConfig {

    static final String BEARER = "bearerAuth";

    @Bean
    public OpenAPI nibMonitorOpenApi(@Value("${info.app.version:unknown}") String version) {
        return new OpenAPI()
            .info(new Info()
                .title("NiB Monitor API")
                .version(version)
                .description("""
                    Log monitoring, multi-hop transaction tracing and PII-protected investigation for Nib International Bank.

                    **Authentication.** Every `/api/**` endpoint except `POST /api/auth/login` needs a JWT:
                    sign in with `POST /api/auth/login`, then use **Authorize** with the returned token.
                    Each endpoint additionally requires a permission (LOGS_VIEW, LOGS_EXPORT, SERVERS_MANAGE,
                    PII_DECRYPT, ALERTS_MANAGE, CHAT_ACCESS) or the ADMIN role.

                    **Customer data.** Account and phone numbers are masked in every response. Plain values are only
                    returned by the audited unmask endpoint, which requires PII_DECRYPT and a written justification.

                    **Errors** use one JSON body: `{status, code, error, message, path}`.
                    """))
            .components(new Components().addSecuritySchemes(BEARER, new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT")
                .description("Token returned by POST /api/auth/login")))
            .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
