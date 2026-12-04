package com.dc.tool;

import java.util.Map;
import java.util.function.BiFunction;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.function.FunctionToolCallback;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
@Profile("openai")
public class ToolCallingService {

    private final ChatClient client;

    public ToolCallingService(ChatClient.Builder builder) {
        ToolCallingManager manager = ToolCallingManager.builder()
                .maxCallsPerTool(3).maxTotalToolCalls(6).build();
        this.client = builder.defaultAdvisors(ToolCallingAdvisor.builder()
                .toolCallingManager(manager).build()).build();
    }

    public ChatResponse chat(String message) {
        return client.prompt().user(message).tools(new CalculatorTools())
                .call().chatResponse();
    }

    public Flux<String> stream(String message) {
        return client.prompt().user(message).tools(new CalculatorTools())
                .stream().content();
    }

    public ChatResponse contextual(String message) {
        return client.prompt().user(message).tools(contextualTool())
                .toolContext(Map.of("factor", 10)).call().chatResponse();
    }

    public record ScaleInput(int value) {}

    public static ToolCallback contextualTool() {
        BiFunction<ScaleInput, ToolContext, Long> function = (input, context) -> {
            if (input == null || context == null
                    || !(context.getContext().get("factor") instanceof Integer factor)) {
                throw new IllegalArgumentException("Missing scaling input or context");
            }
            return (long) input.value() * factor;
        };
        return FunctionToolCallback.builder("scale", function)
                .description("Scale an integer by the application-defined factor")
                .inputType(ScaleInput.class).build();
    }
}
