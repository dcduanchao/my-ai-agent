package com.dc.advisor;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.dc.advisor.controller.AdvisorController;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.AdvisorChain;
import org.springframework.ai.chat.client.advisor.api.BaseAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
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
        List<String> events = new ArrayList<>();
        when(model.call(any(Prompt.class))).thenAnswer(invocation -> {
            events.add("model");
            return response("ok");
        });
        ChatClient client = ChatClient.builder(model)
                .defaultAdvisors(new TraceAdvisor("B", 200, events),
                        new TraceAdvisor("A", 100, events)).build();
        assertEquals("ok", client.prompt().user("hello").call().content());
        assertEquals(List.of("A.before", "B.before", "model", "B.after", "A.after"), events);
    }

    @Test
    void contextReturnsToCallerAndIsIsolatedAcrossRequests() {
//        when(model.call(any(Prompt.class))).thenReturn(response("ok"));
        AdvisorService service = new AdvisorService(ChatClient.builder(model));
        ChatClientResponse first = service.chat("你好");

        System.out.println(first);
        ChatClientResponse second = service.chat("second");
        assertNotNull(first.context().get(ContextAdvisor.TRACE_ID));
        assertNotNull(second.context().get(ContextAdvisor.TRACE_ID));
        assertNotEquals(first.context().get(ContextAdvisor.TRACE_ID),
                second.context().get(ContextAdvisor.TRACE_ID));
        verify(model, times(2)).call(any(Prompt.class));
    }

    @Test
    void rejectedInputNeverCallsModel() {
        AdvisorService service = new AdvisorService(ChatClient.builder(model));
        assertThrows(IllegalArgumentException.class, () -> service.chat("x".repeat(2001)));
        verify(model, never()).call(any(Prompt.class));
    }

    @Test
    void streamingPropagatesContextForEachChunk() {
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(response("Java"), response(" AI")));
        AdvisorService service = new AdvisorService(ChatClient.builder(model));
        List<ChatClientResponse> chunks = service.stream("hello").collectList().block(Duration.ofSeconds(5));
        assertNotNull(chunks);
        assertEquals(2, chunks.size());
        Object id = chunks.getFirst().context().get(ContextAdvisor.TRACE_ID);
        assertNotNull(id);
        assertTrue(chunks.stream().allMatch(chunk -> id.equals(chunk.context().get(ContextAdvisor.TRACE_ID))));
        verify(model).stream(any(Prompt.class));
    }

    @Test
    void rejectedStreamNeverCallsModel() {
        AdvisorService service = new AdvisorService(ChatClient.builder(model));
        assertThrows(IllegalStateException.class, () -> service.stream("x".repeat(2001))
                .collectList().block(Duration.ofSeconds(5)));
        verify(model, never()).stream(any(Prompt.class));
    }

    @Test
    void copiedTailCanExecuteTwiceWithoutRepeatingOuterAdvisor() {
        List<String> events = new ArrayList<>();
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
        ChatClient client = ChatClient.builder(model).defaultAdvisors(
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

    @Test
    void chatAppendsStyleToExistingSystemMessageAndReturnsModelUsage() {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().usage(new DefaultUsage(12, 5, 17, null, 4L, null)).build();
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(response("示例").getResults(), metadata));
        AdvisorService service = new AdvisorService(ChatClient.builder(model).defaultSystem("你是 Java 老师。"));
        AdvisorController.ChatResult result = new AdvisorController(service).chat(new AdvisorController.ChatRequest("解释接口"));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(model).call(prompt.capture());
        assertEquals("你是 Java 老师。\n\n请先给出结论，再用简短的示例解释。", prompt.getValue().getSystemMessage().getText());
        assertEquals("解释接口", prompt.getValue().getUserMessage().getText());
        assertEquals("示例", result.content());
        assertEquals(new TokenUsageAdvisor.TokenUsage(12, 5, 17, 4L), result.usage());
    }

    @Test
    void footerMarksOnlyNormallyCompletedCandidates() {
        ChatGenerationMetadata stop = ChatGenerationMetadata.builder().finishReason("stop").build();
        ChatGenerationMetadata length = ChatGenerationMetadata.builder().finishReason("length").build();
        AssistantMessage answer = AssistantMessage.builder().content("答案").properties(Map.of("source", "demo")).build();
        ChatResponse raw = new ChatResponse(List.of(new Generation(answer, stop),
                new Generation(new AssistantMessage("未写完"), length)));
        when(model.call(any(Prompt.class))).thenReturn(raw);

        AdvisorService service = new AdvisorService(ChatClient.builder(model));
        ChatClientResponse response = service.chat("你好");
        List<Generation> results = response.chatResponse().getResults();
        assertEquals("答案\n\n【回答完毕】", results.getFirst().getOutput().getText());
        assertEquals("demo", results.getFirst().getOutput().getMetadata().get("source"));
        assertEquals("stop", results.getFirst().getMetadata().getFinishReason());
        assertEquals("未写完", results.getLast().getOutput().getText());
        assertEquals("答案", raw.getResult().getOutput().getText());
    }

    @Test
    void streamAddsSystemMessageAndExposesUsageOnlyChunk() {
        ChatResponseMetadata metadata = ChatResponseMetadata.builder().usage(new DefaultUsage(8, 2, 10)).build();
        ChatGenerationMetadata stop = ChatGenerationMetadata.builder().finishReason("stop").build();
        ChatResponse end = new ChatResponse(List.of(new Generation(new AssistantMessage(""), stop)));
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(response("你好"), end, new ChatResponse(List.of(), metadata)));
        AdvisorController controller = new AdvisorController(new AdvisorService(ChatClient.builder(model)));
        List<AdvisorController.ChatResult> chunks = controller.stream(new AdvisorController.ChatRequest("hello"))
                .collectList().block(Duration.ofSeconds(5));

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(model).stream(prompt.capture());
        assertEquals("请先给出结论，再用简短的示例解释。", prompt.getValue().getSystemMessage().getText());
        assertEquals(3, chunks.size());
        assertEquals("你好", chunks.getFirst().content());
        assertEquals("\n\n【回答完毕】", chunks.get(1).content());
        assertNull(chunks.getFirst().usage());
        assertNull(chunks.getLast().content());
        assertEquals(10, chunks.getLast().usage().totalTokens());
        assertEquals(chunks.getFirst().traceId(), chunks.getLast().traceId());
    }

    @Test
    void logsEachStreamChunkAsItArrives() {
        Logger logger = (Logger) LoggerFactory.getLogger(StreamChunkLoggingAdvisor.class);
        Level previousLevel = logger.getLevel();
        ListAppender<ILoggingEvent> logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
        try {
            logger.setLevel(Level.DEBUG);
            ChatGenerationMetadata stop = ChatGenerationMetadata.builder().finishReason("stop").build();
            ChatResponse end = new ChatResponse(List.of(new Generation(new AssistantMessage(""), stop)));
            ChatResponseMetadata usage = ChatResponseMetadata.builder().usage(new DefaultUsage(8, 2, 10)).build();
            when(model.stream(any(Prompt.class))).thenReturn(Flux.just(
                    response("Java"), response(" 接口"), end, new ChatResponse(List.of(), usage)));
            AdvisorService service = new AdvisorService(ChatClient.builder(model));

            service.stream("解释接口").index().doOnNext(chunk ->
                    assertEquals(chunk.getT1() + 1, logs.list.size())).blockLast(Duration.ofSeconds(5));

            assertEquals(4, logs.list.size());
            assertTrue(logs.list.get(0).getFormattedMessage().contains("chunk=1 content=\"Java\""));
            assertTrue(logs.list.get(1).getFormattedMessage().contains("chunk=2 content=\" 接口\""));
            assertTrue(logs.list.get(2).getFormattedMessage().contains("chunk=3 content=\"\\n\\n【回答完毕】\" finishReason=stop"));
            assertTrue(logs.list.get(3).getFormattedMessage().contains("chunk=4 content=null"));
            assertTrue(logs.list.get(3).getFormattedMessage().contains("totalTokens=10"));
        } finally {
            logger.detachAppender(logs);
            logger.setLevel(previousLevel);
            logs.stop();
        }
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
