package com.dc.skills;

import java.io.IOException;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("skills & openai")
public class SkillChatService {
    private final ChatClient client;
    private final SkillCatalog catalog = new SkillCatalog();

    public SkillChatService(ChatClient.Builder builder) {
        this.client = builder.build();
    }

    public String chat(String skill, String question) throws IOException {
        return client.prompt().system(catalog.load(skill)).user(question)
                .call().content();
    }
}
