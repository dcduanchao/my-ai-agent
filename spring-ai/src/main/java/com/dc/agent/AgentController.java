package com.dc.agent;

import java.util.Arrays;
import java.util.List;
import com.dc.harness.AgentHarness;
import com.dc.tool.CalculatorTools;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@Profile("agent & openai")
@RequestMapping("/api/agent")
public class AgentController {
    private final AgentHarness harness;

    public AgentController(ChatModel model, ObjectProvider<ObservationRegistry> registry) {
        List<ToolCallback> tools = Arrays.stream(ToolCallbacks.from(new CalculatorTools()))
                .filter(tool -> "multiply".equals(tool.getToolDefinition().name())).toList();
        this.harness = new AgentHarness(new AgentRuntime(model, tools),
                registry.getIfUnique(() -> ObservationRegistry.NOOP));
    }

    @PostMapping("/run")
    public AgentHarness.Summary run(@RequestBody String question) {
        if (question == null || question.isBlank() || question.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid question");
        }
        return harness.run(question);
    }
}
