package com.dc.mcp.server;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

@Component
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
