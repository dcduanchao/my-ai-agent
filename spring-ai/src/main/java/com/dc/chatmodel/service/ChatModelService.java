package com.dc.chatmodel.service;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;

@Service
@Profile("openai")
public class ChatModelService {

    private final ChatModel chatModel;

    public ChatModelService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    public String chat(String message) {
        return text(chatModel.call(prompt(message)));
    }

    public ChatResponse response(String message) {
        return chatModel.call(prompt(message));
    }

    public Flux<String> stream(String message) {
        return chatModel.stream(prompt(message))
                .map(ChatModelService::text)
                .filter(text -> !text.isEmpty());
    }

    private Prompt prompt(String message) {
        return new Prompt(List.of(
                new SystemMessage("你是一名 Java 技术专家，请用中文回答。"),
                new UserMessage(message)));
    }

    // 流式响应可能只有元数据或工具片段，没有文本；保留有意义的空格。
    private static String text(ChatResponse response) {
        Generation result = response.getResult();
        if (result == null) {
            return "";
        }
        String text = result.getOutput().getText();
        return text == null ? "" : text;
    }
}
