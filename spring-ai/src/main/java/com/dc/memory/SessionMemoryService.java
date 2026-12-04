package com.dc.memory;

import java.time.Duration;
import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.session.SessionService;
import org.springframework.ai.session.SessionEvent;
import org.springframework.ai.session.EventFilter;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
@Profile("openai")
public class SessionMemoryService {

    private final SessionService sessions;
    private final ChatClient client;

    public SessionMemoryService(ChatClient.Builder builder) {
        this.sessions = DefaultSessionService.builder()
                .sessionRepository(InMemorySessionRepository.builder().build())
                .defaultTimeToLive(Duration.ofDays(7)).build();
        this.client = builder.defaultSystem("你是一名 Java 技术专家，请用中文回答。")
                .defaultAdvisors(SessionAdvisors.builder(sessions)
                        .memory(memory -> memory.eventFilter(EventFilter.lastN(8)))
                        .build()).build();
    }

    // sessionId 必须由可信应用层提供；不是鉴权凭证。
    public String chat(String sessionId, String message) {
        return client.prompt().user(message).advisors(SessionAdvisors.session(sessionId))
                .call().content();
    }

    public Flux<String> stream(String sessionId, String message) {
        return client.prompt().user(message).advisors(SessionAdvisors.session(sessionId))
                .stream().content();
    }

    public List<SessionEvent> history(String sessionId) {
        return sessions.getEvents(sessionId);
    }

    public List<Message> activeMessages(String sessionId) {
        return sessions.getActiveMessages(sessionId);
    }

    public void clear(String sessionId) {
        sessions.delete(sessionId);
    }
}
