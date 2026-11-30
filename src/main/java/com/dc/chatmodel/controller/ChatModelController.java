package com.dc.chatmodel.controller;

import com.dc.chatmodel.service.ChatModelService;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Flux;

@RestController
@Profile("openai")
@RequestMapping("/api/chat-model")
public class ChatModelController {

    private final ChatModelService service;

    public ChatModelController(ChatModelService service) {
        this.service = service;
    }

    @PostMapping(value = "/chat", produces = MediaType.APPLICATION_JSON_VALUE)
    public ChatResult chat(@RequestBody ChatRequest request) {
        return new ChatResult(service.chat(requireMessage(request)));
    }

    @PostMapping("/response")
    public ChatResponse response(@RequestBody ChatRequest request) {
        return service.response(requireMessage(request));
    }

    @PostMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> stream(@RequestBody ChatRequest request) {
        return service.stream(requireMessage(request))
                .map(text -> ServerSentEvent.builder(text).build());
    }

    private static String requireMessage(ChatRequest request) {
        if (request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message must not be blank");
        }
        return request.message();
    }

    public record ChatRequest(String message) {}
    public record ChatResult(String content) {}
}
