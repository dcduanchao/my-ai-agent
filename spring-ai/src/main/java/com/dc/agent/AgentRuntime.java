package com.dc.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolCallConfirmationRequiredException;
import org.springframework.ai.model.tool.ToolCallLimitExceededException;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;
import com.dc.harness.RunGuard;

/** 教学版同步 runtime：由应用管理循环，而不是叠加 ToolCallingAdvisor。 */
public final class AgentRuntime {
    public enum Status { COMPLETED, RETURN_DIRECT, ROUND_LIMIT, BUDGET_LIMIT, TOOL_LIMIT, DENIED, WAITING_APPROVAL, FAILED }

    public record Result(Status status, String answer, int rounds, long reportedTokens,
                         List<Message> history, List<String> pendingIds) {
        public Result {
            history = List.copyOf(history);
            pendingIds = List.copyOf(pendingIds);
        }
    }

    private final ChatModel model;
    private final ToolCallingManager manager;
    private final List<ToolCallback> tools;

    public AgentRuntime(ChatModel model, List<ToolCallback> tools) {
        this.model = Objects.requireNonNull(model);
        this.tools = List.copyOf(tools);
        if (this.tools.isEmpty()) throw new IllegalArgumentException("Tools required");
        this.manager = ToolCallingManager.builder()
                .resolutionFallbackEnabled(false)
                .maxCallsPerTool(3).maxTotalToolCalls(6).build();
    }

    public Result run(String question, RunGuard guard) {
        if (question == null || question.isBlank() || question.length() > 4000) {
            throw new IllegalArgumentException("Question must contain 1-4000 characters");
        }
        List<Message> history = new ArrayList<>();
        history.add(new UserMessage(question));
        ToolCallingChatOptions options = ToolCallingChatOptions.builder()
                .toolCallbacks(tools).maxTokens(512).build();
        while (true) {
            if (guard.expired() || guard.tokenLimitReached()) {
                return result(Status.BUDGET_LIMIT, "Budget reached", guard, history, List.of());
            }
            if (!guard.tryStartModelRound()) {
                return result(Status.ROUND_LIMIT, "Model round limit reached", guard, history, List.of());
            }
            Prompt prompt = new Prompt(List.copyOf(history), options);
            try {
                ChatResponse response = model.call(prompt);
                guard.recordUsage(response.getMetadata().getUsage());
                if (response.getResults().size() != 1 || response.getResult() == null) {
                    return result(Status.FAILED, "Expected one model generation", guard, history, List.of());
                }
                AssistantMessage output = response.getResult().getOutput();
                if (guard.expired() || guard.tokenLimitReached()) {
                    history.add(output);
                    return result(Status.BUDGET_LIMIT, "Budget reached", guard, history, List.of());
                }
                if (!response.hasToolCalls()) {
                    history.add(output);
                    return result(Status.COMPLETED, output.getText(), guard, history, List.of());
                }
                // 全批预检：禁止不在当前白名单中的工具，最后一轮不再启动工具。
                if (output.getToolCalls().stream().anyMatch(call -> tools.stream()
                        .noneMatch(tool -> tool.getToolDefinition().name().equals(call.name())))) {
                    history.add(output);
                    return result(Status.DENIED, "Tool not allowed", guard, history, List.of());
                }
                if (!guard.canStartAnotherRound()) {
                    history.add(output);
                    return result(Status.ROUND_LIMIT, "No remaining model round", guard, history, List.of());
                }
                ToolExecutionResult execution = manager.executeToolCalls(prompt, response);
                history = new ArrayList<>(execution.conversationHistory());
                if (execution.returnDirect()) {
                    String answer = ToolExecutionResult.buildGenerations(execution).stream()
                            .map(generation -> String.valueOf(generation.getOutput().getText()))
                            .collect(java.util.stream.Collectors.joining("\n"));
                    return result(Status.RETURN_DIRECT, answer, guard, history, List.of());
                }
            }
            catch (ToolCallConfirmationRequiredException ex) {
                // 教学版仅返回待审批 ID；没有持久化恢复机制，不允许客户端回传伪造历史。
                return result(Status.WAITING_APPROVAL, "Approval required", guard, history, ex.getToolCallIds());
            }
            catch (ToolCallLimitExceededException ex) {
                return result(Status.TOOL_LIMIT, "Tool limit reached", guard,
                        ex.getPartialToolExecutionResult().conversationHistory(), List.of());
            }
            catch (RuntimeException ex) {
                // 不把异常细节、密钥或 prompt 暴露给调用方。
                return result(Status.FAILED, "Execution failed", guard, history, List.of());
            }
        }
    }

    private Result result(Status status, String answer, RunGuard guard, List<Message> history, List<String> pending) {
        return new Result(status, answer, guard.rounds(), guard.reportedTokens(), history, pending);
    }
}
