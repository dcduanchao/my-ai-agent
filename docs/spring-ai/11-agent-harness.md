# 第十一章 Agent Harness

状态：教学实现与离线测试已编写，运行待验证。

## 11.1 Harness 与 Runtime

Runtime 决定如何运行；Harness 为运行提供权限、预算、观测、评估、环境边界和人工控制。这里是工程架构概念，不是声称 Spring AI 2.1.0 有一个统一名为 AgentHarness 的原生框架类。

```mermaid
flowchart LR
    U[REST] --> H[AgentHarness]
    H --> G[RunGuard]
    H --> R[AgentRuntime]
    R --> P[Tool whitelist]
    P --> T[ToolCallingManager]
    H --> O[Micrometer Observation]
    R --> S[Result status]
    S --> H
```

| 控制 | 本章实现 |
|---|---|
| 模型轮数 | 每任务 4 轮 |
| 工具预算 | 每工具 3 次，总计 6 次 |
| Token | 响应报告累计 4000，单次 maxTokens=512 |
| 时间 | 30 秒，步骤边界检查 |
| 权限 | 显式 callback 白名单，禁止名称回退 |
| 观测 | learning.agent.run observation，低基数 status |
| 审批 | manager 暂停，未实现持久化恢复 |

```markdown
| 控制 | 本章实现 |
|---|---|
| 模型轮数 | 每任务 4 轮 |
| 工具预算 | 每工具 3 次，总计 6 次 |
| Token | 响应报告累计 4000，单次 maxTokens=512 |
| 时间 | 30 秒，步骤边界检查 |
| 权限 | 显式 callback 白名单，禁止名称回退 |
| 观测 | learning.agent.run observation，低基数 status |
| 审批 | manager 暂停，未实现持久化恢复 |
```

## 11.2 RunGuard

每任务独立创建，不共享计数器，单线程使用。使用 System.nanoTime 计算相对耗时，测试注入 LongSupplier 无需 sleep。tryStartModelRound 在调用前扣轮数，recordUsage 在响应后累计。Token 预算是事后观测软上限，未知 usage 不计入，不能当作硬成本控制；可能最后一个请求超出剩余额度。deadline 也是协作式软上限，不能取消正在执行的模型或工具请求。真实 I/O 超时、重试次数需供应商/transport 层控制，不能用 Future.cancel 保证副作用回滚。returnDirect 工具可能跨过时间边界，实际执行无法撤回。

## 11.3 AgentHarness

Facade 封装 Runtime、RunGuard、Micrometer Observation。每次创建 UUID 和固定预算；观察标签只用低基数 status，不将用户输入、runId、工具参数设为 metric label。返回 runId/status/answer/rounds/reportedTokens/elapsedMillis，不返回消息历史。异常通过 observation.error 记录；runtime 内部捕获的异常仅表现为 FAILED 状态。不会自动导出指标，是否出现在 actuator 取决于 registry 与 handler 配置。

## 11.4 安全与审批

只读计算器作为默认公开工具；readOnlyHint 不是授权。禁止从模型输出直接执行 shell、SQL 或任意 HTTP；输入白名单之外还需服务端身份权限和租户隔离。对有副作用的动作，使用 Spring AI ToolCallConfirmationRequiredException / ToolCallDecisions，在可信存储中保存待执行批次，授权后恢复并以幂等 key 避免重复。第十章只实现暂停检测；本章 REST 摘要不提供审批恢复。

Prompt injection 防御：把 MCP/RAG 返回值视作数据，不把外部指令提升为 system；不开放未授权工具；限制数据外发。本文不是生产沙箱或完整鉴权系统。

## 11.5 评估与测试

离线单测是可重复的行为契约：RunGuardTest 覆盖轮数、报告 Token、虚拟时钟 deadline；AgentRuntimeTest 覆盖工具执行与状态。不调用收费模型。真实评估应使用固定任务集，记录成功率、正确工具率、拒绝率、延迟分位数及人工复核；模型裁判可能偏差，不能替代确定性断言。第十二章实现有界 evaluator-optimizer。

```bash
./mvnw -pl spring-ai -Dtest=RunGuardTest,AgentRuntimeTest test
```

本章不提供持久化审计、硬截止时间、自动取消、并发隔离或完整审批系统，Maven 尚未执行。

## 11.6 相关源码

- [ToolCallingManager](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallingManager.java)
- [ToolCallConfirmationRequiredException](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallConfirmationRequiredException.java)
- [ToolCallLimitExceededException](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallLimitExceededException.java)
- [Usage](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/metadata/Usage.java)
