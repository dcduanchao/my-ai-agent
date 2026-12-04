package com.dc.memory;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.part.ToolCallPart;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.session.CreateSessionRequest;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.EventType;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.session.compaction.CompactionResult;
import org.springframework.ai.session.compaction.TurnCountTrigger;
import org.springframework.ai.session.compaction.WindowCompactionStrategy;
import com.dc.tool.CalculatorTools;
import reactor.core.publisher.Flux;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SessionMemoryTest {

    private final ChatModel model = mock(ChatModel.class);
    private final SessionService sessions = DefaultSessionService.builder()
            .sessionRepository(InMemorySessionRepository.builder().build()).build();

    private ChatClient client() {
        when(model.getOptions()).thenReturn(ToolCallingChatOptions.builder().model("mock").build());
        return ChatClient.builder(model).defaultAdvisors(SessionAdvisors.builder(sessions).build()).build();
    }

    @Test
    void historyIsReplayedAndSessionsAreIsolated() {
        ChatClient client = client();
        when(model.call(any(Prompt.class))).thenReturn(answer("remembered"), answer("Java"), answer("other"));
        client.prompt().user("I study Java").advisors(SessionAdvisors.session("A")).call().content();
        client.prompt().user("What do I study?").advisors(SessionAdvisors.session("A")).call().content();
        client.prompt().user("new session").advisors(SessionAdvisors.session("B")).call().content();
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(3)).call(prompts.capture());
        assertEquals(List.of("I study Java", "remembered", "What do I study?"),
                texts(prompts.getAllValues().get(1).getInstructions()));
        assertEquals(List.of("new session"), texts(prompts.getAllValues().get(2).getInstructions()));
        assertEquals(4, sessions.getMessages("A").size());
        assertEquals(2, sessions.getMessages("B").size());
        sessions.delete("A");
        assertNull(sessions.findById("A"));
        assertEquals(2, sessions.getMessages("B").size());
    }

    @Test
    void streamStoresAggregatedAssistantMessage() {
        ChatClient client = client();
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(
                chunk("Java", ""), chunk(" AI", "stop")));
        List<String> chunks = client.prompt().user("topic").advisors(SessionAdvisors.session("S"))
                .stream().content().collectList().block(Duration.ofSeconds(5));
        assertNotNull(chunks);
        assertEquals("Java AI", String.join("", chunks));
        assertEquals(List.of("topic", "Java AI"), texts(sessions.getMessages("S")));
    }

    @Test
    void readWindowKeepsFullTurnWithoutDeletingHistory() {
        seed("W");
        assertEquals(List.of("q3", "a3"), sessions.getEvents("W", EventFilter.lastN(1))
                .stream().map(event -> event.getMessage().getText()).toList());
        assertEquals(6, sessions.getMessages("W").size());
    }

    @Test
    void compactionChangesActiveViewButPreservesOriginalLog() {
        seed("C");
        CompactionResult result = sessions.compact("C", new TurnCountTrigger(2),
                WindowCompactionStrategy.builder().lastTurns(1).build());
        assertFalse(result.isUnchanged());
        assertEquals(List.of("q3", "a3"), texts(sessions.getActiveMessages("C")));
        assertEquals(6, sessions.getMessages("C").size());
        assertTrue(sessions.getEvents("C").stream().anyMatch(event -> EventType.COMPACTION.equals(event.getType())));
    }

    @Test
    void toolLoopPersistsIntermediateCallAndResult() {
        ChatClient client = client();
        AssistantMessage call = AssistantMessage.builder().part(ToolCallPart.of(
                new AssistantMessage.ToolCall("call-1", "function", "multiply", "{\"a\":2,\"b\":3}"))).build();
        ChatResponse requested = new ChatResponse(List.of(new Generation(call,
                ChatGenerationMetadata.builder().finishReason("tool_calls").build())));
        when(model.call(any(Prompt.class))).thenReturn(requested, answer("6"));
        assertEquals("6", client.prompt().user("2 * 3").tools(new CalculatorTools())
                .advisors(SessionAdvisors.session("T")).call().content());
        List<Message> history = sessions.getMessages("T");
        assertEquals(4, history.size());
        assertTrue(history.get(1) instanceof AssistantMessage assistant && assistant.hasToolCalls());
        assertTrue(history.get(2) instanceof ToolResponseMessage);
        ToolResponseMessage toolResult = (ToolResponseMessage) history.get(2);
        assertEquals("6", toolResult.getResponses().getFirst().responseData());
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(2)).call(prompts.capture());
        assertEquals(3, prompts.getAllValues().get(1).getInstructions().size());
    }

    @Test
    void systemMessagesAreConfigurationByDefault() {
        sessions.create(CreateSessionRequest.builder().id("S").build());
        assertThrows(IllegalArgumentException.class,
                () -> sessions.appendMessage("S", new SystemMessage("configuration")));
    }

    private void seed(String id) {
        sessions.create(CreateSessionRequest.builder().id(id).build());
        for (int i = 1; i <= 3; i++) {
            sessions.appendMessage(id, new UserMessage("q" + i));
            sessions.appendMessage(id, new AssistantMessage("a" + i));
        }
    }

    private static List<String> texts(List<Message> messages) {
        return messages.stream().map(Message::getText).toList();
    }

    private static ChatResponse answer(String text) {
        return chunk(text, "stop");
    }

    private static ChatResponse chunk(String text, String finishReason) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text),
                ChatGenerationMetadata.builder().finishReason(finishReason).build())));
    }
}
