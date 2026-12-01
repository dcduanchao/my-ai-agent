package com.dc.chatclient.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
@Profile("openai")
public class ChatClientService {

    private final ChatClient client;

    public ChatClientService(ChatClient.Builder builder) {
        // Builder 只在初始化时使用，每次请求创建独立的 RequestSpec。
        this.client = builder.defaultSystem("你是一名 Java 技术专家，请用中文回答。")
                .defaultAdvisors(new SimpleLoggerAdvisor()).build();
    }

    public String chat(String message) {
        return client.prompt().user(message).call().content();
    }

    public ChatResponse response(String message) {
        return client.prompt().user(message).call().chatResponse();
    }

    public String explain(String topic) {
        return client.prompt()
                .user(u -> u.text("请解释 {topic} 的核心原理，并给出一个 Java 示例。")
                        .param("topic", topic))
                .call().content();
    }

    public TopicSummary summarize(String topic) {
        return client.prompt()
                .user(u -> u.text("总结 Java 技术主题：{topic}").param("topic", topic))
                .call().entity(TopicSummary.class);
    }

    public Flux<String> stream(String message) {
        return client.prompt().user(message).stream().content();
    }

    public record TopicSummary(String title, String explanation, java.util.List<String> keyPoints) {}
}
