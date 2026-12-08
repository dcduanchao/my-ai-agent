package com.dc.mcp;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mcp-server")
public class McpCalculator {

    @McpTool(name = "multiply", description = "Multiply two integers exactly",
            annotations = @McpTool.McpAnnotations(readOnlyHint = true,
                    destructiveHint = false, openWorldHint = false))
    public long multiply(
            @McpToolParam(description = "First integer", required = true) int a,
            @McpToolParam(description = "Second integer", required = true) int b) {
        return (long) a * b;
    }
}
