package com.dc.workflow;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import jakarta.annotation.PreDestroy;

@RestController
@Profile("workflow & openai")
@RequestMapping("/api/workflow")
public class WorkflowController {
    private final ExecutorService executor = Executors.newFixedThreadPool(3);
    private final AgentWorkflows workflows;

    public WorkflowController(ChatClient.Builder builder) {
        workflows = new AgentWorkflows(builder.build(), executor);
    }

    @PostMapping("/{pattern}")
    public Object run(@PathVariable("pattern") String pattern, @RequestBody String input) {
        if (input == null || input.isBlank() || input.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid input");
        }
        return switch (pattern) {
            case "chain" -> workflows.chain(input);
            case "route" -> workflows.route(input);
            case "parallel" -> workflows.parallel(input, List.of(AgentWorkflows.Route.GC, AgentWorkflows.Route.CPU));
            case "orchestrate" -> workflows.orchestrate(input);
            case "refine" -> workflows.refine(input);
            default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown workflow");
        };
    }

    @PreDestroy
    public void close() { executor.shutdownNow(); }
}
