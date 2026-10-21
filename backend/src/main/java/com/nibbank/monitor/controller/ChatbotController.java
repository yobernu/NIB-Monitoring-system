package com.nibbank.monitor.controller;

import com.nibbank.monitor.service.ChatbotService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/chat")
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
        String username = authentication != null ? authentication.getName() : "OPERATOR";

        Map<String, Object> result = chatbotService.processQuery(query, username);
        return ResponseEntity.ok(result);
    }
}
