package com.dc.advisor.controller;

import com.dc.advisor.AdvisorService;
import com.dc.advisor.ContextAdvisor;
import com.dc.advisor.TokenUsageAdvisor;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

@RestController
@Profile("openai")
@RequestMapping("/api/advisor")
public class AdvisorController {

    private final AdvisorService service;

    public AdvisorController(AdvisorService service) {
        this.service = service;
    }

    @PostMapping(value = "/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public ChatResult chat(@RequestBody ChatRequest request) {
        return ChatResult.from(service.chat(request.requireMessage()));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ChatResult> stream(@RequestBody ChatRequest request) {
        return service.stream(request.requireMessage()).map(ChatResult::from);
    }

    public record ChatRequest(String message) {
        private String requireMessage() {
            if (message == null || message.isBlank() || message.length() > AdvisorService.MAX_MESSAGE_LENGTH) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "message 必须有内容，且长度不能超过 " + AdvisorService.MAX_MESSAGE_LENGTH);
            }
            return message;
        }
    }

    public record ChatResult(String content, String traceId, TokenUsageAdvisor.TokenUsage usage) {
        private static ChatResult from(ChatClientResponse response) {
            ChatResponse chat = response.chatResponse();
            Generation result = chat == null ? null : chat.getResult();
            String content = result == null ? null : result.getOutput().getText();
            return new ChatResult(content, (String) response.context().get(ContextAdvisor.TRACE_ID),
                    (TokenUsageAdvisor.TokenUsage) response.context().get(TokenUsageAdvisor.USAGE));
        }
    }
}
