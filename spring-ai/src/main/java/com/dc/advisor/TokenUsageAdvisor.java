package com.dc.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

public final class TokenUsageAdvisor implements CallAdvisor, StreamAdvisor {

    public static final String USAGE = "com.dc.advisor.tokenUsage";

    public record TokenUsage(Integer promptTokens, Integer completionTokens, Integer totalTokens,
                             Long cacheReadInputTokens) {}

    @Override
    public String getName() {
        return "TokenUsageAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 50;
    }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        return withUsage(chain.nextCall(request));
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        // 用量可能单独出现在没有正文、没有 finishReason 的块中。
        return chain.nextStream(request).map(this::withUsage);
    }

    private ChatClientResponse withUsage(ChatClientResponse response) {
        ChatResponse chat = response.chatResponse();
        Usage usage = chat == null ? null : chat.getMetadata().getUsage();
        if (usage == null || usage instanceof EmptyUsage) {
            return response;
        }
        TokenUsage tokens = new TokenUsage(usage.getPromptTokens(), usage.getCompletionTokens(),
                usage.getTotalTokens(), usage.getCacheReadInputTokens());
        return response.mutate().context(USAGE, tokens).build();
    }
}
