package com.dc.advisor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AdvisorTest {

    private final ChatModel model = mock(ChatModel.class);

    @BeforeEach
    void configureModel() {
        when(model.getOptions()).thenReturn(ChatOptions.builder().model("mock-model").build());
    }

    @Test
    void orderIsAscendingOnRequestAndDescendingOnResponse() {
        var events = new ArrayList<String>();
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            events.add("model");
            return response("ok");
        });
        var client = ChatClient.builder(model)
                .defaultAdvisors(new TraceAdvisor("B", 200, events),
                        new TraceAdvisor("A", 100, events)).build();
        assertEquals("ok", client.prompt().user("hello").call().content());
        assertEquals(List.of("A.before", "B.before", "model", "B.after", "A.after"), events);
    }

    @Test
    void contextReturnsToCallerAndIsIsolatedAcrossRequests() {
        when(model.call(any(Prompt.class))).thenReturn(response("ok"));
        var service = new AdvisorService(ChatClient.builder(model));
        var first = service.chat("first");
        var second = service.chat("second");
        assertNotNull(first.context().get(ContextAdvisor.TRACE_ID));
        assertNotNull(second.context().get(ContextAdvisor.TRACE_ID));
        assertNotEquals(first.context().get(ContextAdvisor.TRACE_ID),
                second.context().get(ContextAdvisor.TRACE_ID));
        verify(model, times(2)).call(any(Prompt.class));
    }

    @Test
    void rejectedInputNeverCallsModel() {
        var service = new AdvisorService(ChatClient.builder(model));
        assertThrows(IllegalArgumentException.class, () -> service.chat("x".repeat(2001)));
        verify(model, never()).call(any(Prompt.class));
    }

    @Test
    void streamingPropagatesContextForEachChunk() {
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(response("Java"), response(" AI")));
        var service = new AdvisorService(ChatClient.builder(model));
        var chunks = service.stream("hello").collectList().block(Duration.ofSeconds(5));
        assertNotNull(chunks);
        assertEquals(2, chunks.size());
        var id = chunks.getFirst().context().get(ContextAdvisor.TRACE_ID);
        assertNotNull(id);
        assertTrue(chunks.stream().allMatch(chunk -> id.equals(chunk.context().get(ContextAdvisor.TRACE_ID))));
        verify(model).stream(any(Prompt.class));
    }

    @Test
    void rejectedStreamNeverCallsModel() {
        var service = new AdvisorService(ChatClient.builder(model));
        assertThrows(IllegalStateException.class, () -> service.stream("x".repeat(2001))
                .collectList().block(Duration.ofSeconds(5)));
        verify(model, never()).stream(any(Prompt.class));
    }

    @Test
    void copiedTailCanExecuteTwiceWithoutRepeatingOuterAdvisor() {
        var events = new ArrayList<String>();
        when(model.call(any(Prompt.class))).thenReturn(response("first"), response("second"));
        CallAdvisor repeat = new CallAdvisor() {
            @Override public String getName() { return "RepeatForLearning"; }
            @Override public int getOrder() { return 200; }
            @Override
            public ChatClientResponse adviseCall(ChatClientRequest request, CallAdvisorChain chain) {
                chain.copy(this).nextCall(request);
                return chain.copy(this).nextCall(request);
            }
        };
        var client = ChatClient.builder(model).defaultAdvisors(
                new TraceAdvisor("outer", 100, events), repeat,
                new TraceAdvisor("inner", 300, events)).build();
        assertEquals("second", client.prompt().user("hello").call().content());
        assertEquals(List.of("outer.before", "inner.before", "inner.after",
                "inner.before", "inner.after", "outer.after"), events);
        verify(model, times(2)).call(any(Prompt.class));
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }

    private record TraceAdvisor(String name, int order, List<String> events) implements BaseAdvisor {
        @Override public String getName() { return name; }
        @Override public int getOrder() { return order; }
        @Override public ChatClientRequest before(ChatClientRequest request, AdvisorChain chain) {
            events.add(name + ".before");
            return request;
        }
        @Override public ChatClientResponse after(ChatClientResponse response, AdvisorChain chain) {
            events.add(name + ".after");
            return response;
        }
    }
}
