package com.nibbank.monitor.controller;

import com.nibbank.monitor.service.ChatbotService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/chat")
@org.springframework.security.access.prepost.PreAuthorize("hasAuthority('CHAT_ACCESS')")
public class ChatbotController {

    private final ChatbotService chatbotService;

    public ChatbotController(ChatbotService chatbotService) {
        this.chatbotService = chatbotService;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> queryChatbot(
            @RequestBody Map<String, String> payload,
            Authentication authentication) {

        String query = payload != null ? payload.get("query") : null;
        if (query != null && query.length() > 500) {
            throw com.nibbank.monitor.exception.ApiException.badRequest("Query must be at most 500 characters");
        }
        Map<String, Object> result = new java.util.HashMap<>(chatbotService.processQuery(query, authentication.getName()));
        // Defence in depth: replies are composed from log text and must never carry customer PII
        Object reply = result.get("reply");
        if (reply instanceof String text) {
            result.put("reply", com.nibbank.monitor.util.PiiMasker.maskText(text));
        }
        return ResponseEntity.ok(result);
    }
}
