package com.dc.chatmodel.service;

import com.alibaba.fastjson2.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;


@Slf4j
@Service
@Profile("openai")
public class ChatModelService {



    private final ChatModel chatModel;

    public ChatModelService(ChatModel chatModel) {
        this.chatModel = chatModel;
    }
    //如果只想修改某个参数，同时保留模型的其他默认配置，可以使用
    //ChatOptions options = chatModel.getOptions()
    //        .mutate()
    //        .withTemperature(0.2)
    //        .build();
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
//        ChatOptions options = chatModel.getOptions()
//                .mutate()
//                .temperature(0.2)
//                .build();
        return new Prompt(List.of(
                new SystemMessage("你是一名 Java 技术专家，请用中文回答。200字以内"),
                new UserMessage(message)));
    }

    // 流式响应可能只有元数据或工具片段，没有文本；保留有意义的空格。
    private static String text(ChatResponse response) {
        log.info("restul text={}", JSONObject.toJSONString(response));
        Generation result = response.getResult();
        if (result == null) {
            return "";
        }
        String text = result.getOutput().getText();
        return text == null ? "" : text;
    }
}
