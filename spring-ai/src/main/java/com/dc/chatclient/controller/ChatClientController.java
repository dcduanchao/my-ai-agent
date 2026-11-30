package com.dc.chatclient.controller;

import com.dc.chatclient.service.ChatClientService;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

@RestController
@Profile("openai")
@RequestMapping("/api/chat-client")
public class ChatClientController {

    private final ChatClientService service;

    public ChatClientController(ChatClientService service) {
        this.service = service;
    }

    @PostMapping("/chat")
    public ChatResult chat(@RequestBody ChatRequest request) {
        return new ChatResult(service.chat(requireMessage(request)));
    }

    @PostMapping("/response")
    public ChatResponse response(@RequestBody ChatRequest request) {
        return service.response(requireMessage(request));
    }

    @PostMapping("/template")
    public ChatResult template(@RequestBody ChatRequest request) {
        return new ChatResult(service.explain(requireMessage(request)));
    }

    @PostMapping("/structured")
    public ChatClientService.TopicSummary structured(@RequestBody ChatRequest request) {
        return service.summarize(requireMessage(request));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody ChatRequest request) {
        return service.stream(requireMessage(request))
                .map(text -> ServerSentEvent.builder(text).build());
    }

    private static String requireMessage(ChatRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message must not be blank");
        }
        return request.message();
    }

    public record ChatRequest(String message) {}
    public record ChatResult(String content) {}
}
