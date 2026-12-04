package com.dc.config;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisor;
import org.springframework.ai.chat.client.advisor.api.StreamAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;

import reactor.core.publisher.Flux;

import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

public class ToolMonitorAdvisor implements CallAdvisor, StreamAdvisor {

    /**
     * 工具调用记录
     */
    private final List<AssistantMessage.ToolCall> toolCalls =
            new CopyOnWriteArrayList<>();

    /**
     * 工具调用 ID，用于去重
     */
    private final Set<String> seenCalls =
            ConcurrentHashMap.newKeySet();

    @Override
    public String getName() {
        return "ToolMonitorAdvisor";
    }

    @Override
    public int getOrder() {
        return ToolCallingAdvisor.DEFAULT_ORDER + 100;
    }

    /**
     * 同步调用
     */
    @Override
    public ChatClientResponse adviseCall(
            ChatClientRequest request,
            CallAdvisorChain chain) {

        ChatClientResponse response = chain.nextCall(request);

        recordToolCalls(response);

        return response;
    }

    /**
     * 流式调用
     */
    @Override
    public Flux<ChatClientResponse> adviseStream(
            ChatClientRequest request,
            StreamAdvisorChain chain) {

        return chain.nextStream(request)
                .doOnNext(this::recordToolCalls);
    }

    /**
     * 公共工具调用统计逻辑
     */
    private void recordToolCalls(ChatClientResponse response) {

        if (response == null || response.chatResponse() == null) {
            return;
        }

        response.chatResponse()
                .getResults()
                .forEach(generation -> {

                    var output = generation.getOutput();

                    if (output != null && output.hasToolCalls()) {

                        output.getToolCalls().forEach(toolCall -> {

                            if (toolCall.id() != null
                                    && !toolCall.id().isBlank()
                                    && seenCalls.add(toolCall.id())) {

                                toolCalls.add(toolCall);
                            }
                        });
                    }
                });
    }

    /**
     * 获取所有工具调用记录
     */
    public List<AssistantMessage.ToolCall> getToolCalls() {
        return List.copyOf(toolCalls);
    }

    /**
     * 获取工具调用总次数
     */
    public int getToolCallCount() {
        return toolCalls.size();
    }

    /**
     * 按工具名称统计调用次数
     */
    public Map<String, Long> getToolCallCounts() {

        return toolCalls.stream()
                .collect(Collectors.groupingBy(
                        AssistantMessage.ToolCall::name,
                        Collectors.counting()
                ));
    }

    /**
     * 打印统计结果
     */
    public void printSummary() {

        System.out.println("\n========== Tool 统计 ==========");

        System.out.println("工具调用总次数：" + getToolCallCount());

        getToolCallCounts().forEach((name, count) ->
                System.out.println(name + "：" + count + " 次")
        );

        for (int i = 0; i < toolCalls.size(); i++) {

            var toolCall = toolCalls.get(i);

            System.out.println("\n工具 " + (i + 1));
            System.out.println("名称：" + toolCall.name());
            System.out.println("参数：" + toolCall.arguments());
            System.out.println("ID：" + toolCall.id());
        }

        System.out.println("================================");
    }

    /**
     * 清空统计记录
     */
    public void reset() {
        toolCalls.clear();
        seenCalls.clear();
    }
}