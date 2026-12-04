package com.dc.memory;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;

import static org.junit.jupiter.api.Assertions.assertEquals;

// 仅用于对比 2.1.0 已废弃的传统记忆机制。
@SuppressWarnings("removal")
class LegacyMemoryTest {
    @Test
    void windowPreservesSystemAndCompleteRecentTurn() {
        ChatMemory memory = MessageWindowChatMemory.builder().maxMessages(4).build();
        memory.add("A", List.of(new SystemMessage("system"),
                new UserMessage("q1"), new AssistantMessage("a1"),
                new UserMessage("q2"), new AssistantMessage("a2")));
        assertEquals(List.of("system", "q2", "a2"),
                memory.get("A").stream().map(Message::getText).toList());
    }
}
