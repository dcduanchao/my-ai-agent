package com.dc.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;

public final class PromptStyleAdvisor implements BaseAdvisor {

    private static final String INSTRUCTION = "请先给出结论，再用简短的示例解释。";

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 40;
    }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        Prompt prompt = request.prompt().augmentSystemMessage(system -> {
            String original = system.getText();
            String text = original.isBlank() ? INSTRUCTION : original + "\n\n" + INSTRUCTION;
            return system.mutate().text(text).build();
        });
        return request.mutate().prompt(prompt).build();
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        return response;
    }
}
