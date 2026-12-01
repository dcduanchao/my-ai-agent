package com.dc.advisor;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
@Profile("openai")
public class AdvisorService {

    private final ChatClient client;

    public AdvisorService(ChatClient.Builder builder) {
        // 刻意打乱注册顺序，实际执行由 getOrder 决定。
        this.client = builder.defaultAdvisors(new GuardrailAdvisor(2000),
                new ContextAdvisor(), new LoggingAdvisor()).build();
    }

    public ChatClientResponse chat(String message) {
        return client.prompt().user(message).call().chatClientResponse();
    }

    public Flux<ChatClientResponse> stream(String message) {
        return client.prompt().user(message).stream().chatClientResponse();
    }
}
