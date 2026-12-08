# 第十二章 Workflow / Multi-Agent

状态：五类工作流示例、REST 与离线测试已编写；Maven 与真实模型待验证。

## 12.1 Workflow 与 Agent

Workflow 将模型与工具放进预定义程序路径；Agent 动态选择动作。优先采用最简单可满足需求的结构，不能因为多个角色 prompt 就宣称实现了多个独立自主 Agent。这里用同一 ChatClient 的角色化 worker 学习 supervisor/worker 编排，尚非有独立状态、工具、内存和自治循环的多 Agent 平台。

| 模式 | 模型调用次数上界（不含底层重试） | 场景 |
|---|---:|---|
| Chain | 2 | 抽取证据后生成报告 |
| Routing | 2 | 分类后选择专家 |
| Parallelization | 3 | 多视角分析 |
| Orchestrator-Workers | 5 | 动态子任务与汇总 |
| Evaluator-Optimizer | 6 | 生成、审核、有限修订 |

```markdown
| 模式 | 模型调用次数上界（不含底层重试） | 场景 |
|---|---:|---|
| Chain | 2 | 抽取证据后生成报告 |
| Routing | 2 | 分类后选择专家 |
| Parallelization | 3 | 多视角分析 |
| Orchestrator-Workers | 5 | 动态子任务与汇总 |
| Evaluator-Optimizer | 6 | 生成、审核、有限修订 |
```

## 12.2 Chain

```mermaid
flowchart LR
    A[监控证据] --> B[Extract evidence]
    B --> C[Generate report]
    C --> D[输出]
```

AgentWorkflows.chain 逐步调用 ChatClient，前一步输出作为后一步 user data；控制路径由 Java 决定。注意累积误差及丢失上下文，正式系统应保留原始证据引用。

## 12.3 Routing

```mermaid
flowchart TD
    A[Input] --> B[Classifier]
    B -->|GC| C[GC specialist]
    B -->|CPU| D[CPU specialist]
    B -->|GENERAL 或未知| E[Generalist]
```

通过 Route enum 白名单限制分支，未知分类回退 GENERAL。模型不会生成任意类名、网络地址或工具。rolePrompt 使用 switch，属于策略选择。

## 12.4 Parallelization

```mermaid
flowchart LR
    A[Input] --> B[GC worker]
    A --> C[CPU worker]
    B --> D[Ordered results]
    C --> D
```

parallel 使用注入 Executor 与 CompletableFuture，每次任务最多三个不同角色；结果按输入顺序汇总。生产 Controller 固定三线程，应用退出 shutdownNow；线程池排队未设全局界限，不具备租户并发配额，失败不会自动取消其他 worker，不能直接当生产执行器。离线测试使用 Runnable::run 确定顺序，不证明真实并行性能。

## 12.5 Orchestrator-Workers

```mermaid
flowchart TD
    A[Task] --> B[Orchestrator: Plan]
    B --> C{白名单校验}
    C -->|有效| D[1-3 role workers]
    C -->|无效| E[失败]
    D --> F[Aggregator]
    F --> G[Report]
```

使用 ChatClient.call().entity(Plan.class) 返回结构化计划，Java 校验任务数量、枚举类型和重复项，再执行 parallel。WorkerResult 保留角色，聚合模型只处理结果。模型决定子任务组合，不决定任意执行权限。真实多 Agent 可将 worker 替换为第十章独立 Runtime，并提供各自工具、状态、预算和隔离；当前未实现这一层。

## 12.6 Evaluator-Optimizer

```mermaid
flowchart TD
    A[Draft] --> B[Review]
    B -->|accepted| C[Return accepted]
    B -->|rejected 且未达上限| D[Revise]
    D --> B
    B -->|第三次仍拒绝| E[Return not accepted]
```

Review record 提供 accepted、feedback，最多 3 次审核和 2 次修订；未通过返回 accepted=false，不伪造通过。模型评估不能保证事实正确，需规则或人工评估。structured output 解析失败直接失败，不无限重试。

## 12.7 REST 和测试

代码 com.dc.workflow.AgentWorkflows、WorkflowController。真实模型调用使用 openai,workflow profile，沿用既有 OpenAI/Ollama/Qdrant 配置。

```bash
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai,workflow
curl -H 'Content-Type: text/plain' -d '观察到CPU高、GC暂停增加，请分析缺少哪些证据' http://localhost:9090/api/workflow/orchestrate
./mvnw -pl spring-ai -Dtest=AgentWorkflowsTest test
```

其余路径：POST /api/workflow/chain、route、parallel、refine。文本输入，响应根据模式为字符串或结构化对象。未添加认证，限本地学习。工作流未接入第十一章全局 RunGuard，仅实现单次流程的节点数上限；不宣称全局时间/Token 预算已实现。

测试使用真实 ChatClient + Mockito ChatModel：chain 传递证据、route fallback、parallel 顺序、非法计划拒绝、evaluator 接受与上限。没有真实模型请求。Maven 未执行。

## 12.8 源码与总结

- [Spring AI v2.1.0 Effective Agents](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/effective-agents.adoc)：五类模式，示例而非统一 Workflow API。
- [ChatClient](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/ChatClient.java)
- [ToolCallingAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ToolCallingAdvisor.java)

至此 Spring AI 12 章学习代码与笔记已编写；先验证所有待测项目，再按 roadmap 转入 Spring AI Alibaba，不自动改版本。
