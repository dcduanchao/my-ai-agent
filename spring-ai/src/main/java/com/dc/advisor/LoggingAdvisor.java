package com.dc.advisor;

import com.alibaba.fastjson2.JSONObject;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.core.Ordered;
import reactor.core.publisher.Flux;

import java.util.Map;

public final class LoggingAdvisor implements CallAdvisor, StreamAdvisor {

    private static final Logger log = LoggerFactory.getLogger(LoggingAdvisor.class);

    @Override
    public String getName() { return "LoggingAdvisor"; }

    @Override
    public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 10; }

    @Override
    public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
        long start = System.nanoTime();
        try {
            Map<String, @Nullable Object> context =
                    request.context();
            log.info("LoggingAdvisor context={}", JSONObject.toJSONString(context));
            return chain.nextCall(request);
        } finally {
            // 不记录 Prompt、响应文本、工具参数或密钥。
            log.info("advisor call elapsedNs={}", System.nanoTime() - start);
        }
    }

    @Override
    public Flux<ChatClientResponse> adviseStream(ChatClientRequest request, StreamAdvisorChain chain) {
        return Flux.defer(() -> {
            long start = System.nanoTime();
            return Flux.defer(() -> chain.nextStream(request))
                    .doFinally(signal -> log.info("advisor stream signal={} elapsedNs={}",
                            signal, System.nanoTime() - start));
        });
    }
}
