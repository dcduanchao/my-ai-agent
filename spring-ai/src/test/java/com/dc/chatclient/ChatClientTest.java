package com.dc.chatclient;

import com.dc.chatclient.service.ChatClientService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ChatClientTest {

    private final ChatModel model = mock(ChatModel.class);

    @BeforeEach
    void configureModel() {
        // ChatClientUtils 会读取模型默认 options 并调用 mutate()。
        when(model.getOptions()).thenReturn(ChatOptions.builder()
                .model("mock-model").temperature(0.7).maxTokens(1024).build());
    }

    @Test
    void callSpecDoesNotInvokeModelUntilTerminalMethod() {
        when(model.call(any(Prompt.class))).thenReturn(response("hello"));
        var spec = ChatClient.create(model).prompt().user("hello").call();
        verify(model, never()).call(any(Prompt.class));
        assertEquals("hello", spec.content());
        verify(model).call(any(Prompt.class));
    }

    @Test
    void templateAndDefaultSystemBecomePrompt() {
        when(model.call(any(Prompt.class))).thenReturn(response("answer"));
        var service = new ChatClientService(ChatClient.builder(model));
        assertEquals("answer", service.explain("JVM"));
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(model).call(captor.capture());
        var prompt = captor.getValue();
        assertEquals("你是一名 Java 技术专家，请用中文回答。", prompt.getSystemMessage().getText());
        assertTrue(prompt.getUserMessage().getText().contains("JVM"));
        assertFalse(prompt.getUserMessage().getText().contains("{topic}"));
    }

    @Test
    void requestOptionsAndDefaultsAreIsolated() {
        when(model.call(any(Prompt.class))).thenReturn(response("answer"));
        var client = ChatClient.builder(model).defaultSystem("default").build();
        client.prompt().system("temporary").user("first")
                .options(ChatOptions.builder().temperature(0.2)).call().content();
        client.prompt().user("second").call().content();
        var captor = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(captor.capture());
        var first = captor.getAllValues().get(0);
        var second = captor.getAllValues().get(1);
        assertEquals("temporary", first.getSystemMessage().getText());
        assertEquals("default", second.getSystemMessage().getText());
        assertEquals(0.2, first.getOptions().getTemperature(), 0.00001);
        assertEquals(0.7, second.getOptions().getTemperature(), 0.00001);
        assertEquals(Integer.valueOf(1024), first.getOptions().getMaxTokens());
    }

    @Test
    void structuredOutputConvertsJson() {
        when(model.call(any(Prompt.class))).thenReturn(response(
                "{\"title\":\"JVM\",\"explanation\":\"Java 虚拟机\",\"keyPoints\":[\"GC\"]}"));
        var service = new ChatClientService(ChatClient.builder(model));
        var summary = service.summarize("JVM");
        assertNotNull(summary);
        assertEquals("JVM", summary.title());
        assertEquals(List.of("GC"), summary.keyPoints());
    }

    @Test
    void streamingKeepsWhitespaceAndSkipsEmptyChunks() {
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(
                response("Java"), new ChatResponse(List.of()), response(" "), response("AI")));
        var service = new ChatClientService(ChatClient.builder(model));
        assertEquals(List.of("Java", " ", "AI"),
                service.stream("hello").collectList().block(Duration.ofSeconds(5)));
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text))));
    }
}
