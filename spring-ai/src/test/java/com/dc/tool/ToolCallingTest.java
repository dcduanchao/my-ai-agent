package com.dc.tool;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallConfirmationRequiredException;
import org.springframework.ai.model.tool.ToolCallDecision;
import org.springframework.ai.model.tool.ToolCallDecisions;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ToolCallingTest {

    private final ChatModel model = mock(ChatModel.class);

    @BeforeEach
    void options() {
        // 必须使用支持工具的 Options，而不是普通 ChatOptions。
        when(model.getOptions()).thenReturn(ToolCallingChatOptions.builder().model("mock").build());
    }

    @Test
    void methodAndFunctionCallbacksExecuteRealCode() {
        ToolCallback callback = Arrays.stream(ToolCallbacks.from(new CalculatorTools()))
                .filter(c -> c.getToolDefinition().name().equals("multiply")).findFirst().orElseThrow();
        assertTrue(callback.getToolDefinition().inputSchema().contains("\"a\""));
        assertEquals("32768", callback.call("{\"a\":128,\"b\":256}"));
        ToolCallback scale = ToolCallingService.contextualTool();
        assertFalse(scale.getToolDefinition().inputSchema().contains("\"factor\""));
        assertEquals("70", scale.call("{\"value\":7}", new ToolContext(Map.of("factor", 10))));
    }

    @Test
    void actualToolResultIsSentBackForSecondModelRound() {
        when(model.call(any(Prompt.class))).thenReturn(tool("call-1", "multiply"), answer("32768"));
        ChatResponse result = new ToolCallingService(ChatClient.builder(model)).chat("128 * 256");
        assertEquals("32768", result.getResult().getOutput().getText());
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        assertResult(prompts.getAllValues().get(1), "call-1", "32768");
    }

    @Test
    void streamExecutesToolAndReturnsFinalText() {
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(tool("call-1", "multiply")),
                Flux.just(answer("32768")));
        List<String> chunks = new ToolCallingService(ChatClient.builder(model))
                .stream("128 * 256").collectList().block(Duration.ofSeconds(5));
        assertNotNull(chunks);
        assertEquals("32768", String.join("", chunks));
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).stream(prompts.capture());
        assertResult(prompts.getAllValues().get(1), "call-1", "32768");
    }

    @Test
    void returnDirectSkipsSecondModelRound() {
        when(model.call(any(Prompt.class))).thenReturn(tool("call-1", "multiplyDirect"));
        ChatResponse result = new ToolCallingService(ChatClient.builder(model)).chat("calculate directly");
        assertEquals("32768", result.getResult().getOutput().getText());
        assertEquals(ToolExecutionResult.FINISH_REASON, result.getResult().getMetadata().getFinishReason());
        verify(model).call(any(Prompt.class));
    }

    @Test
    void limitStopsLoopAfterOneExecution() {
        ToolCallingManager manager = ToolCallingManager.builder().maxCallsPerTool(1).build();
        ChatClient client = ChatClient.builder(model).defaultAdvisors(
                ToolCallingAdvisor.builder().toolCallingManager(manager).build()).build();
        when(model.call(any(Prompt.class))).thenReturn(tool("call-1", "multiply"), tool("call-2", "multiply"));
        ChatResponse result = client.prompt().user("calculate").tools(new CalculatorTools())
                .call().chatResponse();
        assertEquals(ToolCallLimitExceededException.FINISH_REASON,
                result.getResult().getMetadata().getFinishReason());
        verify(model, times(2)).call(any(Prompt.class));
    }

    @Test
    void approvalPausesAndManagerSupportsExplicitDecisions() {
        ChatResponse requested = tool("call-1", "confirmMultiply");
        when(model.call(any(Prompt.class))).thenReturn(requested);
        ChatResponse paused = new ToolCallingService(ChatClient.builder(model)).chat("calculate with approval");
        assertEquals(List.of("call-1"), ToolCallDecisions.awaitingDecision(paused));
        verify(model).call(any(Prompt.class));

        ToolCallingManager manager = ToolCallingManager.builder().build();
        Prompt prompt = new Prompt("calculate", ToolCallingChatOptions.builder()
                .toolCallbacks(ToolCallbacks.from(new CalculatorTools())).build());
        assertThrows(ToolCallConfirmationRequiredException.class, () -> manager.executeToolCalls(prompt, requested));
        ToolExecutionResult denied = manager.executeToolCalls(prompt, requested,
                ToolCallDecisions.of(ToolCallDecision.deny("call-1")));
        ToolResponseMessage deniedMessage = (ToolResponseMessage) denied.conversationHistory().getLast();
        assertEquals(ToolCallDecision.DEFAULT_DENY_MESSAGE, deniedMessage.getResponses().getFirst().responseData());
        ToolExecutionResult allowed = manager.executeToolCalls(prompt, requested,
                ToolCallDecisions.of(ToolCallDecision.allow("call-1")));
        ToolResponseMessage allowedMessage = (ToolResponseMessage) allowed.conversationHistory().getLast();
        assertEquals("32768", allowedMessage.getResponses().getFirst().responseData());
    }

    private static void assertResult(Prompt prompt, String id, String value) {
        ToolResponseMessage message = (ToolResponseMessage) prompt.getInstructions().getLast();
        assertEquals(id, message.getResponses().getFirst().id());
        assertEquals(value, message.getResponses().getFirst().responseData());
    }

    private static ChatResponse tool(String id, String name) {
        AssistantMessage message = AssistantMessage.builder().part(ToolCallPart.of(
                new AssistantMessage.ToolCall(id, "function", name, "{\"a\":128,\"b\":256}"))).build();
        return new ChatResponse(List.of(new Generation(message,
                ChatGenerationMetadata.builder().finishReason("tool_calls").build())));
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text),
                ChatGenerationMetadata.builder().finishReason("stop").build())));
    }
}
