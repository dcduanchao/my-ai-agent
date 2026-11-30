package com.dc.chatmodel.service;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ChatModelServiceTest {

    private final ChatModel model = mock(ChatModel.class);
    private final ChatModelService service = new ChatModelService(model);

    @Test
    void synchronousCallBuildsPromptAndReturnsText() {
        when(model.call(any(Prompt.class))).thenReturn(response("Java Agent"));
        assertThat(service.chat("什么是 Agent？")).isEqualTo("Java Agent");
        verify(model).call(argThat((Prompt p) -> p.getInstructions().size() == 2));
    }

    @Test
    void streamingSkipsMetadataOnlyChunksButKeepsSpaces() {
        when(model.stream(any(Prompt.class))).thenReturn(Flux.just(
                response("Java"), new ChatResponse(List.of()), response(" "), response("Agent")));
        assertThat(service.stream("介绍 Agent").collectList().block(Duration.ofSeconds(2)))
                .containsExactly("Java", " ", "Agent");
    }

    @Test
    void rawResponseIsPreserved() {
        ChatResponse expected = response("hello");
        when(model.call(any(Prompt.class))).thenReturn(expected);
        assertThat(service.response("hello")).isSameAs(expected);
    }

    private static ChatResponse response(String text) {
        return new ChatResponse(List.of(new Generation(AssistantMessage.builder().content(text).build())));
    }
}
