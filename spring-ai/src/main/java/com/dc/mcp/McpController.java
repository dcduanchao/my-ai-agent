package com.dc.mcp;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("mcp-client & openai")
@RequestMapping("/api/mcp")
public class McpController {
    private final McpChatService service;

    public McpController(McpChatService service) {
        this.service = service;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody String question) {
        return service.chat(question);
    }
}
