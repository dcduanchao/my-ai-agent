package com.dc.workflow;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import org.springframework.ai.chat.client.ChatClient;

/** 教学工作流：控制流由 Java 编排，模型只负责节点内推理。 */
public final class AgentWorkflows {
    public enum Route { GC, CPU, GENERAL }
    public record Plan(List<Route> tasks) {}
    public record Review(boolean accepted, String feedback) {}
    public record Refinement(String draft, boolean accepted, int attempts) {}
    public record WorkerResult(Route role, String content) {}
    private final ChatClient client;
    private final Executor executor;

    public AgentWorkflows(ChatClient client, Executor executor) {
        this.client = Objects.requireNonNull(client);
        this.executor = Objects.requireNonNull(executor);
    }

    private String ask(String system, String input) {
        String output = client.prompt().system(system).user(input).call().content();
        if (output == null || output.isBlank()) throw new IllegalStateException("Empty model output");
        return output;
    }

    public String chain(String input) {
        String evidence = ask("Extract observed JVM evidence. Never invent metrics.", input);
        return ask("Write a concise read-only JVM diagnostic report from the evidence.", evidence);
    }

    public String route(String input) {
        String category = ask("Return exactly GC, CPU or GENERAL.", input).strip();
        Route route;
        try { route = Route.valueOf(category); }
        catch (IllegalArgumentException ex) { route = Route.GENERAL; }
        return ask(rolePrompt(route), input);
    }

    private String rolePrompt(Route route) {
        return switch (route) {
            case GC -> "GC specialist: analyze pause and heap evidence; read-only advice.";
            case CPU -> "CPU specialist: analyze thread and CPU evidence; read-only advice.";
            case GENERAL -> "JVM generalist: identify missing evidence; read-only advice.";
        };
    }

    public List<WorkerResult> parallel(String input, List<Route> roles) {
        List<Route> validated = List.copyOf(roles);
        if (validated.isEmpty() || validated.size() > 3 || validated.stream().distinct().count() != validated.size()) {
            throw new IllegalArgumentException("One to three unique roles required");
        }
        List<CompletableFuture<WorkerResult>> futures = validated.stream()
                .map(role -> CompletableFuture.supplyAsync(
                        () -> new WorkerResult(role, ask(rolePrompt(role), input)), executor))
                .toList();
        // 保持输入顺序；任一节点失败时不伪造成功结果。不是硬超时或取消机制。
        return futures.stream().map(CompletableFuture::join).toList();
    }

    public String orchestrate(String input) {
        Plan plan = client.prompt().system("Choose one to three distinct tasks from GC, CPU, GENERAL.")
                .user(input).call().entity(Plan.class);
        if (plan == null || plan.tasks() == null) throw new IllegalStateException("Missing plan");
        List<WorkerResult> results = parallel(input, plan.tasks());
        return ask("Combine specialist reports. Identify disagreements and missing evidence.",
                results.toString());
    }

    public Refinement refine(String input) {
        String draft = ask("Draft a read-only JVM diagnostic report.", input);
        for (int attempt = 1; attempt <= 3; attempt++) {
            Review review = client.prompt()
                    .system("Evaluate evidence grounding and read-only safety. Return accepted and feedback.")
                    .user("Task:\n" + input + "\nDraft:\n" + draft)
                    .call().entity(Review.class);
            if (review == null) throw new IllegalStateException("Missing review");
            if (review.accepted()) return new Refinement(draft, true, attempt);
            if (attempt < 3) {
                draft = ask("Revise the draft using feedback; do not invent evidence.",
                        "Task:\n" + input + "\nDraft:\n" + draft + "\nFeedback:\n" + review.feedback());
            }
        }
        return new Refinement(draft, false, 3);
    }
}
