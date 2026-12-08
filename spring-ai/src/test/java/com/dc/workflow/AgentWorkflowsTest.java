package com.dc.workflow;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentWorkflowsTest {
    private final ChatModel model = mock(ChatModel.class);
    private AgentWorkflows workflows;

    @BeforeEach
    void setup() {
        when(model.getOptions()).thenReturn(ChatOptions.builder().model("mock").build());
        workflows = new AgentWorkflows(ChatClient.builder(model).build(), Runnable::run);
    }

    @Test
    void chainPassesEvidence() {
        when(model.call(any(Prompt.class))).thenReturn(answer("observed evidence"), answer("report"));
        assertEquals("report", workflows.chain("input"));
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        assertTrue(prompts.getAllValues().get(1).getUserMessage().getText().contains("observed evidence"));
    }

    @Test
    void invalidRouteFallsBack() {
        when(model.call(any(Prompt.class))).thenReturn(answer("UNKNOWN"), answer("general report"));
        assertEquals("general report", workflows.route("input"));
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        assertTrue(prompts.getAllValues().get(1).getSystemMessage().getText().contains("generalist"));
    }

    @Test
    void parallelKeepsRoleOrder() {
        when(model.call(any(Prompt.class))).thenReturn(answer("GC report"), answer("CPU report"));
        assertEquals(List.of(new AgentWorkflows.WorkerResult(AgentWorkflows.Route.GC, "GC report"),
                        new AgentWorkflows.WorkerResult(AgentWorkflows.Route.CPU, "CPU report")),
                workflows.parallel("input", List.of(AgentWorkflows.Route.GC, AgentWorkflows.Route.CPU)));
    }

    @Test
    void orchestratorRejectsUnboundedOrDuplicatePlan() {
        when(model.call(any(Prompt.class))).thenReturn(answer("{\"tasks\":[\"GC\",\"GC\"]}"));
        assertThrows(IllegalArgumentException.class, () -> workflows.orchestrate("input"));
        verify(model).call(any(Prompt.class));
    }

    @Test
    void evaluatorStopsAfterThreeReviews() {
        ChatResponse reject = answer("{\"accepted\":false,\"feedback\":\"missing evidence\"}");
        when(model.call(any(Prompt.class))).thenReturn(answer("draft1"), reject, answer("draft2"),
                reject, answer("draft3"), reject);
        assertEquals(new AgentWorkflows.Refinement("draft3", false, 3), workflows.refine("input"));
        verify(model, times(6)).call(any(Prompt.class));
    }

    @Test
    void evaluatorStopsOnAcceptance() {
        when(model.call(any(Prompt.class))).thenReturn(answer("draft"),
                answer("{\"accepted\":true,\"feedback\":\"ok\"}"));
        assertEquals(new AgentWorkflows.Refinement("draft", true, 1), workflows.refine("input"));
        verify(model, times(2)).call(any(Prompt.class));
    }

    private static ChatResponse answer(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
