package com.dc.mcp;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("mcp-client & openai")
public class McpChatService {
    private final ChatClient client;
    private final SyncMcpToolCallbackProvider provider;

    public McpChatService(ChatClient.Builder builder, SyncMcpToolCallbackProvider provider) {
        this.provider = provider;
        this.client = builder.defaultAdvisors(ToolCallingAdvisor.builder()
                .toolCallingManager(ToolCallingManager.builder()
                        .maxCallsPerTool(3).maxTotalToolCalls(6).build())
                .build()).build();
    }

    public ChatResponse chat(String question) {
        return client.prompt().user(question)
                .tools(provider.getToolCallbacks())
                .call().chatResponse();
    }
}
