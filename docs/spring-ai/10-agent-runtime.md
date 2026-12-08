# 第十章 Agent Runtime / ReAct / Agent Loop

状态：源码笔记、教学实现、离线测试已编写；Maven 与真实模型待验证。

## 10.1 概念与架构

Agent 根据观察结果决定下一步，Workflow 按代码预定义路径运行。ReAct 将推理与行动交替组织，不要求公开模型内部思维，只记录可观察的动作、结果、状态与终止原因。Runtime 是状态、工具调度及循环控制层；Harness 是外部运行约束与治理层。

| 方式 | 适用场景 |
|---|---|
| ChatClient + ToolCallingAdvisor | 简单工具循环 |
| ChatModel + ToolCallingManager | 自定义状态和执行轮数 |
| State Graph | 复杂条件编排（后续 Alibaba 学习） |

```markdown
| 方式 | 适用场景 |
|---|---|
| ChatClient + ToolCallingAdvisor | 简单工具循环 |
| ChatModel + ToolCallingManager | 自定义状态和执行轮数 |
| State Graph | 复杂条件编排（后续 Alibaba 学习） |
```

```mermaid
flowchart TD
    A[UserMessage] --> B[Guard 检查预算]
    B --> C[ChatModel.call]
    C --> D{ToolCall?}
    D -->|否| E[COMPLETED]
    D -->|是| F[白名单与轮数预检]
    F --> G[ToolCallingManager]
    G --> H[ToolResponseMessage]
    H --> I[完整历史]
    I --> B
    G --> J[审批暂停 / 直接返回 / 工具限制]
    B --> K[预算或轮数终止]
```

## 10.2 原生源码链路

ToolCallingAdvisor.adviceCall 使用 chain.copy(this) 继续下游链；循环根据 hasToolCalls 决定，调用 manager.executeToolCalls，使用 conversationHistory 构造下一轮。returnDirect 通过 ToolExecutionResult.buildGenerations 直接输出。它还捕获审批与工具次数异常。不要在自定义底层循环外再次套 ToolCallingAdvisor，避免重复调度。

DefaultToolCallingManager 从有 tool calls 的 generation 提取 AssistantMessage，建立 ToolContext，执行审批预检（整个 batch 暂停），按历史中的 tool response 计数，解析 callback 并执行；返回 user/assistant/tool history。2.1.0 支持 resolutionFallbackEnabled(false)，限制解析到请求工具。ToolCallLimitExceededException 可带部分已执行结果，不能无条件重放整个批次。

## 10.3 实现

代码 com.dc.agent.AgentRuntime 使用真实 ChatModel、ToolCallingChatOptions、ToolCallingManager，不新增框架依赖。每次调用的 history 独立，模型返回一条 generation 才处理；限制模型输出 maxTokens=512、每工具 3 次及总工具 6 次。模型轮数上限由 RunGuard 管理。最后一轮不再启动工具（即使 returnDirect 也保守停止）；未知工具全批拒绝。模型请求可见工具由构造器提供，不通过名称回退查找。返回 COMPLETED、RETURN_DIRECT、ROUND_LIMIT、BUDGET_LIMIT、TOOL_LIMIT、DENIED、WAITING_APPROVAL、FAILED。失败不暴露异常正文。工具错误若被框架转换为工具响应，模型仍可能给出结果，COMPLETED 不等于事实正确。

```java
List<ToolCallback> tools = Arrays.stream(ToolCallbacks.from(new CalculatorTools()))
        .filter(tool -> "multiply".equals(tool.getToolDefinition().name())).toList();
AgentRuntime runtime = new AgentRuntime(chatModel, tools);
AgentRuntime.Result result = runtime.run("计算 6 * 7",
        new RunGuard(4, 4000, Duration.ofSeconds(30)));
```

上述示例使用 org.springframework.ai.support.ToolCallbacks、org.springframework.ai.tool.ToolCallback、com.dc.tool.CalculatorTools、com.dc.agent.AgentRuntime、com.dc.harness.RunGuard、java.util.Arrays/List、java.time.Duration。

审批仅示范暂停，不存储不可篡改的待审批 Prompt/ChatResponse，不提供 resume API；生产恢复须保存原始请求和响应、身份与审批决策，并使用 manager.executeToolCalls(prompt, response, decisions)。不能信任客户端重建的 tool calls。跨进程 checkpoint、长期 Memory、自动 RAG/MCP/Skills 选择暂未接入。

## 10.4 REST 与测试

使用 openai,agent profile 启动（现有 openai profile 同时配置 Ollama/Qdrant，需相应本地服务或自行覆盖，不修改旧配置）。

```bash
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai,agent
curl -H 'Content-Type: text/plain' -d '请用工具计算6乘7' http://localhost:9090/api/agent/run
./mvnw -pl spring-ai -Dtest=AgentRuntimeTest test
```

AgentController 使用第十一章 Harness，只开放乘法工具；测试 Mock ChatModel、真实工具与 manager，覆盖工具响应进入第二轮、拒绝未知工具、轮数、审批暂停、returnDirect。未执行 Maven，不声称通过。

## 10.5 源码索引

- [ToolCallingAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ToolCallingAdvisor.java)
- [DefaultToolCallingManager](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/DefaultToolCallingManager.java)
- [ToolExecutionResult](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolExecutionResult.java)
