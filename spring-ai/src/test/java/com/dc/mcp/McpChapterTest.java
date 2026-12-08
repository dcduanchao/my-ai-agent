package com.dc.mcp;

import java.util.List;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.mcp.SyncMcpToolCallback;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class McpChapterTest {
    @Test
    void calculatorAvoidsIntOverflow() {
        assertThat(new McpCalculator().multiply(Integer.MAX_VALUE, 2))
                .isEqualTo(4294967294L);
    }

    @Test
    void adapterUsesOriginalRemoteNameAndArguments() {
        McpSyncClient client = mock(McpSyncClient.class);
        Tool tool = mock(Tool.class);
        when(tool.name()).thenReturn("multiply");
        CallToolResult result = mock(CallToolResult.class);
        when(result.content()).thenReturn(List.of(McpSchema.TextContent.builder("42").build()));
        when(client.callTool(any(CallToolRequest.class))).thenReturn(result);

        SyncMcpToolCallback callback = SyncMcpToolCallback.builder()
                .mcpClient(client).tool(tool).prefixedToolName("remote_multiply").build();
        assertThat(callback.call("{\"a\":6,\"b\":7}")).contains("42");
        ArgumentCaptor<CallToolRequest> captor = ArgumentCaptor.forClass(CallToolRequest.class);
        verify(client).callTool(captor.capture());
        assertThat(captor.getValue().name()).isEqualTo("multiply");
        assertThat(captor.getValue().arguments()).containsKeys("a", "b");
    }
}
