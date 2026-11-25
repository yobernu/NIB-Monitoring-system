package com.nibbank.monitor.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Single-page-app fallback: client-side routes (/logs, /alerts, /users/..., deep links and page refreshes)
 * are served by index.html so React Router can render them.
 * Excluded: /api/** (JSON 404s stay JSON), /assets/**, /error, /actuator/**, the dev-only API docs
 * (/docs, /swagger-ui/**, /v3/**), and any path segment containing a dot
 * (static files such as favicon.ico or *.js resolve normally or 404).
 */
@Controller
public class SpaForwardController {

    private static final String SEGMENT = "{path:^(?!api$|assets$|error$|actuator$|docs$|swagger-ui$|v3$)[^.]*}";

    @GetMapping({"/" + SEGMENT, "/" + SEGMENT + "/**"})
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
