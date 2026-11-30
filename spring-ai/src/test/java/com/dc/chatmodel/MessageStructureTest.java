package com.dc.chatmodel;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.part.*;
import org.springframework.ai.chat.prompt.ChatOptions;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class MessageStructureTest {

    @Test
    void orderedPartsAndTextProjection() {
        var message = AssistantMessage.builder()
                .part(TextPart.of("A"))
                .part(ReasoningPart.of("模拟推理片段"))
                .part(TextPart.of("B"))
                .build();
        assertEquals("AB", message.getText());
        assertEquals(3, message.getParts().size());
        assertEquals(1, message.getReasoning().size());
        assertThrows(UnsupportedOperationException.class,
                () -> message.getParts().add(TextPart.of("C")));
    }

    @Test
    void partialToolCallIsNotExecutableCandidate() {
        var call = new AssistantMessage.ToolCall("call_01", "function",
                "getJvmMetrics", "{}");
        var part = ToolCallPart.of(call);
        var partial = AssistantMessage.builder()
                .part(StreamingParts.partial(part, 0)).build();
        assertFalse(partial.hasToolCalls());
        assertTrue(partial.getToolCalls().isEmpty());

        // 已完整的模拟参数，仅用于验证框架过滤机制，不执行工具。
        var complete = AssistantMessage.builder()
                .part(StreamingParts.complete(part, 0)).build();
        assertTrue(complete.hasToolCalls());
        assertEquals(List.of(call), complete.getToolCalls());
    }

    @Test
    void toolResultKeepsCorrelationId() {
        var result = new ToolResultPart("call_01", "getJvmMetrics",
                List.of(TextPart.of("mock-result")), false, null, Map.of());
        var message = ToolResponseMessage.builder().result(result).build();
        assertEquals("call_01", message.getResults().getFirst().id());
        assertEquals("mock-result", message.getResponses().getFirst().responseData());
        assertEquals("", message.getText());
    }

    @Test
    void combineOptionsOverridesScalarsAndAppendsStops() {
        var base = ChatOptions.builder().model("mock-model").temperature(0.7)
                .stopSequences(List.of("A")).build();
        var merged = base.mutate().combineWith(ChatOptions.builder()
                .temperature(0.2).stopSequences(List.of("B"))).build();
        assertEquals("mock-model", merged.getModel());
        assertEquals(0.2, merged.getTemperature(), 0.00001);
        assertEquals(List.of("A", "B"), merged.getStopSequences());
        assertEquals(0.7, base.getTemperature(), 0.00001);
    }
}
