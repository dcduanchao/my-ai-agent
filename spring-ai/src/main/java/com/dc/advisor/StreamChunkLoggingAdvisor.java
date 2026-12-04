package com.dc.advisor;

import com.alibaba.fastjson2.JSON;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

public final class StreamChunkLoggingAdvisor implements StreamAdvisor {

    private static final Logger log = LoggerFactory.getLogger(StreamChunkLoggingAdvisor.class);

    @Override
    public String getName() {
        return "StreamChunkLoggingAdvisor";
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 25;
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        Flux<ChatClientResponse> responses = chain.nextStream(request);
        if (!log.isDebugEnabled()) {
            return responses;
        }
        // 每次订阅单独编号，每收到一块就记录并继续向客户端转发。
        return responses.index((index, response) -> {
            logChunk(index + 1, response);
            return response;
        });
    }

    private void logChunk(long number, ChatClientResponse response) {
        ChatResponse chat = response.chatResponse();
        Generation result = chat == null ? null : chat.getResult();
        String content = result == null ? null : result.getOutput().getText();
        String finishReason = result == null ? null : result.getMetadata().getFinishReason();
        log.debug("traceId={} chunk={} content={} finishReason={} usage={}",
                response.context().get(ContextAdvisor.TRACE_ID), number, JSON.toJSONString(content),
                finishReason, response.context().get(TokenUsageAdvisor.USAGE));
    }
}
