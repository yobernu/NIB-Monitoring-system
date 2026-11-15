package com.nibbank.monitor.security;

import com.nibbank.monitor.support.AbstractIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * Security review automation (Phase 5): enumerates EVERY /api endpoint registered in the application, so an
 * endpoint added later cannot slip through without authentication or an explicit authorisation rule.
 */
class EndpointInventoryTest extends AbstractIntegrationTest {

    /** The only endpoint reachable without a token. */
    private static final Set<String> PUBLIC = Set.of("POST /api/auth/login");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    private record Endpoint(String method, String pattern, HandlerMethod handler) {
        String key() {
            return method + " " + pattern;
        }
    }

    private List<Endpoint> apiEndpoints() {
        List<Endpoint> result = new ArrayList<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mappings.getHandlerMethods().entrySet()) {
            Set<RequestMethod> methods = e.getKey().getMethodsCondition().getMethods();
            for (String pattern : e.getKey().getPatternValues()) {
                if (!pattern.startsWith("/api/")) {
                    continue;
                }
                for (RequestMethod m : methods.isEmpty() ? Set.of(RequestMethod.GET) : methods) {
                    result.add(new Endpoint(m.name(), pattern, e.getValue()));
                }
            }
        }
        return result;
    }

    @Test
    @DisplayName("Inventory is complete: the API surface is discovered (guards against an empty scan)")
    void inventoryIsNotEmpty() {
        assertTrue(apiEndpoints().size() > 40, "only " + apiEndpoints().size() + " endpoints found");
    }

    @Test
    @DisplayName("Every /api endpoint except login rejects anonymous requests with 401")
    void everyEndpointRequiresAuthentication() throws Exception {
        List<String> open = new ArrayList<>();
        for (Endpoint ep : apiEndpoints()) {
            if (PUBLIC.contains(ep.key())) {
                continue;
            }
            String uri = ep.pattern().replaceAll("\\{[^}]+}", "1");
            int status = statusOf(request(HttpMethod.valueOf(ep.method()), uri));
            if (status != 401) {
                open.add(ep.key() + " -> " + status);
            }
        }
        assertTrue(open.isEmpty(), "endpoints reachable without authentication: " + open);
    }

    @Test
    @DisplayName("Every /api endpoint declares its authorisation rule (@PreAuthorize on the method or controller)")
    void everyEndpointDeclaresAuthorisation() {
        List<String> undeclared = new ArrayList<>();
        for (Endpoint ep : apiEndpoints()) {
            if (PUBLIC.contains(ep.key())) {
                continue;
            }
            boolean declared = AnnotatedElementUtils.hasAnnotation(ep.handler().getMethod(), PreAuthorize.class)
                || AnnotatedElementUtils.hasAnnotation(ep.handler().getBeanType(), PreAuthorize.class);
            if (!declared) {
                undeclared.add(ep.key() + " (" + ep.handler().getShortLogMessage() + ")");
            }
        }
        assertTrue(undeclared.isEmpty(), "endpoints without an explicit @PreAuthorize: " + undeclared);
    }
}
