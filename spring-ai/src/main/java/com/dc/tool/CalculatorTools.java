package com.dc.tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

public final class CalculatorTools {

    @Tool(name = "multiply", description = "Multiply two integers exactly")
    public long multiply(@ToolParam(description = "First integer") int a,
                         @ToolParam(description = "Second integer") int b) {
        return (long) a * b;
    }

    @Tool(name = "multiplyDirect", description = "Multiply and return result directly", returnDirect = true)
    public long multiplyDirect(int a, int b) {
        return multiply(a, b);
    }

    @Tool(name = "confirmMultiply", description = "Multiply only after explicit approval",
            requiresConfirmation = true)
    public long confirmMultiply(int a, int b) {
        return multiply(a, b);
    }
}
