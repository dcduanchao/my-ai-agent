package com.dc.advisor;

import java.util.List;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.TextPart;
import org.springframework.ai.chat.metadata.FinishReasonCategory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.Ordered;

public final class ResponseFooterAdvisor implements BaseAdvisor {

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 60;
    }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        return request;
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        ChatResponse chat = response.chatResponse();
        if (chat == null || chat.getResults().isEmpty()) {
            return response;
        }
        List<Generation> results = chat.getResults().stream().map(this::appendFooterIfCompleted).toList();
        return response.mutate().chatResponse(new ChatResponse(results, chat.getMetadata())).build();
    }

    private Generation appendFooterIfCompleted(Generation generation) {
        AssistantMessage message = generation.getOutput();
        if (generation.getMetadata().getFinishReasonCategory() != FinishReasonCategory.COMPLETED
                || message.hasToolCalls()) {
            return generation;
        }
        // 追加文本片段，保留模型返回的原始消息片段和元数据。
        AssistantMessage formatted = message.mutate().part(TextPart.of("\n\n【回答完毕】")).build();
        return new Generation(formatted, generation.getMetadata());
    }
}
