package com.dc.agent;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import com.dc.harness.RunGuard;
import com.dc.tool.CalculatorTools;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentRuntimeTest {
    private final ChatModel model = mock(ChatModel.class);

    private AgentRuntime runtime(String name) {
        List<ToolCallback> tools = Arrays.stream(ToolCallbacks.from(new CalculatorTools()))
                .filter(callback -> name.equals(callback.getToolDefinition().name())).toList();
        return new AgentRuntime(model, tools);
    }

    private RunGuard guard(int rounds) { return new RunGuard(rounds, 4000, Duration.ofMinutes(1)); }

    @Test
    void actualToolOutputFeedsNextRound() {
        when(model.call(any(Prompt.class))).thenReturn(tool("multiply"), answer("42"));
        AgentRuntime.Result result = runtime("multiply").run("6 * 7", guard(4));
        assertEquals(AgentRuntime.Status.COMPLETED, result.status());
        assertEquals("42", result.answer());
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(captor.capture());
        ToolResponseMessage last = (ToolResponseMessage) captor.getAllValues().get(1).getInstructions().getLast();
        assertEquals("42", last.getResponses().getFirst().responseData());
    }

    @Test
    void rejectsUnlistedTool() {
        when(model.call(any(Prompt.class))).thenReturn(tool("multiplyDirect"));
        assertEquals(AgentRuntime.Status.DENIED, runtime("multiply").run("test", guard(4)).status());
        verify(model).call(any(Prompt.class));
    }

    @Test
    void stopsBeforeToolWhenNoRoundRemains() {
        when(model.call(any(Prompt.class))).thenReturn(tool("multiply"));
        assertEquals(AgentRuntime.Status.ROUND_LIMIT, runtime("multiply").run("test", guard(1)).status());
        verify(model).call(any(Prompt.class));
    }

    @Test
    void pausesConfirmation() {
        when(model.call(any(Prompt.class))).thenReturn(tool("confirmMultiply"));
        AgentRuntime.Result result = runtime("confirmMultiply").run("test", guard(4));
        assertEquals(AgentRuntime.Status.WAITING_APPROVAL, result.status());
        assertEquals(List.of("call-1"), result.pendingIds());
    }

    @Test
    void directReturn() {
        when(model.call(any(Prompt.class))).thenReturn(tool("multiplyDirect"));
        AgentRuntime.Result result = runtime("multiplyDirect").run("test", guard(4));
        assertEquals(AgentRuntime.Status.RETURN_DIRECT, result.status());
        assertEquals("42", result.answer());
        verify(model).call(any(Prompt.class));
    }

    private static ChatResponse tool(String name) {
        AssistantMessage message = AssistantMessage.builder().part(ToolCallPart.of(
                new AssistantMessage.ToolCall("call-1", "function", name, "{\"a\":6,\"b\":7}"))).build();
        return new ChatResponse(List.of(new Generation(message)));
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
