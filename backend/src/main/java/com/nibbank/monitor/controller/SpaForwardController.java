package com.nibbank.monitor.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Single-page-app fallback: client-side routes (/logs, /alerts, /users/..., deep links and page refreshes)
 * are served by index.html so React Router can render them.
 * Excluded: /api/** (JSON 404s stay JSON), /assets/**, /error, and any path segment containing a dot
 * (static files such as favicon.ico or *.js resolve normally or 404).
 */
@Controller
public class SpaForwardController {

    private static final String SEGMENT = "{path:^(?!api$|assets$|error$)[^.]*}";

    @GetMapping({"/" + SEGMENT, "/" + SEGMENT + "/**"})
    public String forwardToIndex() {
        return "forward:/index.html";
    }
}
