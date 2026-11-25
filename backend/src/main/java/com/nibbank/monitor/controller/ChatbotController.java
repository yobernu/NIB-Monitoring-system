package com.nibbank.monitor.controller;

import com.nibbank.monitor.service.ChatbotService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/chat")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('CHAT_ACCESS')")
@Tag(name = "Operations Assistant", description = "Rule-based assistant (not AI) for transaction traces, node status, recent errors, statistics and response-code explanations.")
public class ChatbotController {

    private final ChatbotService chatbotService;

    public ChatbotController(ChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    @Operation(summary = "Ask the operations assistant", description = "Matches the question against fixed rules (e.g. 'trace FT26208HRF1H', 'show server status', 'explain code 51') and answers from stored telemetry. Replies are PII-masked and limited to what the caller's permissions allow.")
    @PostMapping
    public ResponseEntity<Map<String, Object>> queryChatbot(
            @RequestBody Map<String, String> payload,
            Authentication authentication) {

        String query = payload != null ? payload.get("query") : null;
        if (query != null && query.length() > 500) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Query must be at most 500 characters");
        }
        java.util.Set<String> authorities = authentication.getAuthorities().stream()
            .map(org.springframework.security.core.GrantedAuthority::getAuthority)
            .collect(java.util.stream.Collectors.toUnmodifiableSet());
        Map<String, Object> result = new java.util.HashMap<>(chatbotService.processQuery(query, authorities));
        // Defence in depth: replies are composed from log text and must never carry customer PII
        Object reply = result.get("reply");
        if (reply instanceof String text) {
            result.put("reply", com.nibbank.monitor.util.PiiMasker.maskText(text));
        }
        return ResponseEntity.ok(result);
    }
}
