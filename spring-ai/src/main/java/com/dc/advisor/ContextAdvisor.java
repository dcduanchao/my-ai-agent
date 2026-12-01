package com.dc.advisor;

import java.util.UUID;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.core.Ordered;

public final class ContextAdvisor implements BaseAdvisor {

    public static final String TRACE_ID = "com.dc.advisor.traceId";

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 20; }

    @Override
    public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
        // 每次请求生成独立 ID，不把业务上下文自动写进模型 Prompt。
        return request.mutate().context(TRACE_ID, UUID.randomUUID().toString()).build();
    }

    @Override
    public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
        return response;
    }
}
