# Spring AI 2.1 Session Memory 会话记忆详解

> 学习基准：JDK 21、Spring Boot、Spring AI 2.1。本文整理前文技术笔记，代码未实际编译验证；具体 API、默认值与版本发布状态以所使用版本的官方文档及源码为准。

## 1. 会话记忆的作用

LLM 调用通常是无状态的。应用需要将历史消息与当前请求一起传递给模型，才能实现多轮对话。Session Memory 将完整历史（Event Log）与实际提供给模型的有效视图（Active View）分离，使上下文压缩不必直接删除原始历史。

## 2. 新旧 API 对照

| 旧版 | 新版 |
|---|---|
| `ChatMemory` | `SessionService` |
| `ChatMemoryRepository` | `SessionRepository` |
| `MessageChatMemoryAdvisor` | `SessionAdvisors` |
| `MessageWindowChatMemory` | `EventFilter` / `WindowCompactionStrategy` |
| `InMemoryChatMemoryRepository` | `InMemorySessionRepository` |
| `JdbcChatMemoryRepository` | `JdbcSessionRepository` |
| Conversation ID | Session ID |
| 社区版 `SlidingWindowCompactionStrategy` | `WindowCompactionStrategy` |
| 社区版 `maxEvents(n)` | `lastEvents(n)` |

## 3. 核心概念

| 概念 | 含义 |
|---|---|
| Session | 独立会话 |
| Session ID | 会话标识 |
| Event | 会话事件，如用户消息、模型回复、工具响应 |
| Turn | 从用户请求到模型完成回复的一轮交互 |
| Event Log | 完整事件日志 |
| Active View | 当前有效会话视图 |
| Compaction | 上下文压缩 |
| Summary | 历史摘要 |
| Recall | 历史召回 |

普通一问一答通常包含两个消息事件；工具调用可能使一轮包含更多事件。

```mermaid
flowchart TD
 A[用户请求] --> B[读取 Active View]
 B --> C[构建 Prompt 并调用 LLM]
 C --> D[保存会话事件]
 D --> E{满足压缩条件?}
 E -->|是| F[执行压缩策略]
 E -->|否| G[结束本轮]
 F --> G
```

## 4. 核心组件

- `SessionRepository`：底层会话及事件存储。
- `SessionService`：会话生命周期、事件追加、查询与压缩。
- `SessionMemoryAdvisor`：历史读取及模型调用过程中的记忆管理。
- `SessionTurnAdvisor`：轮次生命周期及压缩判断。
- `SessionAdvisors`：统一构建 Advisor。

### 4.1 内存存储示例

```java
@Bean
public SessionService sessionService() {
    return DefaultSessionService.builder()
            .sessionRepository(InMemorySessionRepository.builder().build())
            .build();
}
```

### 4.2 JDBC 持久化示例

```xml
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-model-session-jdbc</artifactId>
</dependency>
<dependency>
    <groupId>com.mysql</groupId>
    <artifactId>mysql-connector-j</artifactId>
    <scope>runtime</scope>
</dependency>
```

```yaml
spring:
  datasource:
    url: jdbc:mysql://localhost:3306/spring_ai
    username: root
    password: ${DB_PASSWORD}
  ai:
    session:
      repository:
        jdbc:
          initialize-schema: always
```

开发环境可使用自动初始化；生产环境建议独立管理数据库迁移。配置键及依赖坐标需与实际版本核对。

### 4.3 ChatClient 配置

```java
@Bean
public ChatClient chatClient(ChatModel chatModel, SessionService service) {
    return ChatClient.builder(chatModel)
            .defaultAdvisors(SessionAdvisors.builder(service)
                    .compaction(new TurnCountTrigger(20),
                            WindowCompactionStrategy.builder()
                                    .lastTurns(10)
                                    .build())
                    .build())
            .build();
}
```

### 4.4 多轮对话

```java
String answer = chatClient.prompt()
        .user("我叫什么名字？")
        .advisors(SessionAdvisors.session(sessionId))
        .call()
        .content();
```

使用相同的 sessionId 共享同一会话历史；生产环境必须校验会话归属，并避免同一会话的并发写入冲突。

## 5. Compaction 上下文压缩

压缩用于限制长期对话的上下文增长，减少 Token 消耗及无关历史干扰。

- Trigger：决定什么时候压缩。
- Strategy：决定压缩后保留哪些历史。
- Summarizer：决定如何总结旧历史。

### 5.1 TurnCountTrigger

```java
new TurnCountTrigger(20)
```

按有效视图中的真实用户对话轮数判断，超过 20 轮时触发压缩，而非按数据库累计历史计数。

### 5.2 TokenCountTrigger

```java
TokenCountTrigger.builder()
        .threshold(8000)
        .build();
```

按估算 Token 数量触发，适合长文本及 Agent 场景。

### 5.3 CompositeCompactionTrigger

```java
CompositeCompactionTrigger.anyOf(
        new TurnCountTrigger(20),
        TokenCountTrigger.builder().threshold(8000).build()
);
```

任一条件满足即可触发。自动压缩属于轮次结束后的处理，不能保证当前请求一定低于模型上下文上限。

## 6. WindowCompactionStrategy 参数详解（重点）

### 6.1 Builder 参数总览

| 方法 | 参数类型 | 含义 |
|---|---|---|
| `lastEvents(n)` | int | 以最近事件数量为窗口目标 |
| `lastTurns(n)` | int | 以最近完整对话轮数为窗口目标 |
| `tokenBudget(n)` | int | 以估算 Token 数为窗口预算 |
| `window(window)` | CompactionWindow | 直接指定窗口规则 |
| `tokenCountEstimator(estimator)` | TokenCountEstimator | 自定义 Token 估算器 |
| `summarizer(summarizer)` | CompactionSummarizer | 对移出的历史生成摘要 |
| `build()` | 无 | 构建策略 |

前文整理的默认窗口为 `lastEvents(20)`，默认估算器为 `JTokkitTokenCountEstimator`，默认不启用摘要；这些默认值请以实际依赖版本的 Builder 源码为准。

`lastEvents`、`lastTurns`、`tokenBudget` 是不同窗口模式，应选择一种，而不是当作三个叠加的条件。

### 6.2 lastEvents(int n)

```java
WindowCompactionStrategy.builder()
        .lastEvents(4)
        .build();
```

压缩时尝试保留最近 4 个事件，并考虑完整轮次边界。

```text
压缩前：
Turn 1: E1(User), E2(Assistant)
Turn 2: E3(User), E4(Assistant)
Turn 3: E5(User), E6(Assistant)

lastEvents(4) 压缩后：
Turn 2: E3, E4
Turn 3: E5, E6
```

#### lastEvents(1) 为什么可能保留两个事件？

最新完整轮次需要受到保护。在普通一问一答示例中，最近一轮的 User 与 Assistant 均保留，因此实际数量为 2，而非严格为 1。

#### lastEvents(3) 为什么可能只保留两个事件？

最近三个事件为 E4、E5、E6，E4 属于上一轮的 Assistant。如果切点向下一个完整轮次边界调整，则最终保留 E5、E6。

| 配置 | 示例中的保留事件 | 保留轮次 |
|---|---|---|
| `lastEvents(1)` | E5、E6 | 1 |
| `lastEvents(2)` | E5、E6 | 1 |
| `lastEvents(3)` | E5、E6 | 1 |
| `lastEvents(4)` | E3–E6 | 2 |
| `lastEvents(6)` | E1–E6 | 3 |

上述为无固定事件、无摘要的简化示例。实际事件数可因工具调用、固定事件和轮次边界而变化。

### 6.3 lastTurns(int n)

```java
WindowCompactionStrategy.builder()
        .lastTurns(2)
        .build();
```

保留最近两个完整对话轮次，即使某轮包含多次工具调用。

```text
Turn 1: User -> Assistant                         (2 events)
Turn 2: User -> Tool Call -> Tool Response -> AI  (4 events)
Turn 3: User -> Assistant                         (2 events)

lastTurns(2): 保留 Turn 2 和 Turn 3，共 6 个事件。
```

相比 lastEvents，lastTurns 更符合普通聊天与 Agent 的业务交互语义。

### 6.4 tokenBudget(int maxTokens)

```java
WindowCompactionStrategy.builder()
        .tokenBudget(4000)
        .build();
```

尝试在估算预算内保留最近上下文。

| 轮次 | 估算 Token |
|---|---:|
| T1 | 1000 |
| T2 | 2000 |
| T3 | 1500 |
| T4 | 1000 |
| T5 | 500 |
| 合计 | 6000 |

4000 Token 预算下，简化示例保留 T3–T5（3000 Token），不能再加入完整的 T2。

注意：固定事件可能占用预算；最新完整轮次可能超预算；估算并不等于实际计费。工具定义、RAG 内容、当前请求和模型输出需要另外预留空间。

### 6.5 window(CompactionWindow window)

```java
WindowCompactionStrategy.builder()
        .window(CompactionWindow.lastTurns(10))
        .build();
```

等价于直接调用 `lastTurns(10)`。适合根据配置动态创建窗口。

```java
CompactionWindow window = switch (type) {
    case "events" -> CompactionWindow.lastEvents(size);
    case "turns" -> CompactionWindow.lastTurns(size);
    case "tokens" -> CompactionWindow.tokenBudget(size);
    default -> throw new IllegalArgumentException(type);
};
```

### 6.6 tokenCountEstimator(TokenCountEstimator estimator)

```java
TokenCountEstimator estimator = new JTokkitTokenCountEstimator();
WindowCompactionStrategy strategy = WindowCompactionStrategy.builder()
        .tokenBudget(4000)
        .tokenCountEstimator(estimator)
        .build();
```

建议触发器与策略使用相同估算器，避免阈值与预算的估算标准不一致。

### 6.7 summarizer(CompactionSummarizer summarizer)

```java
WindowCompactionStrategy.builder()
        .lastTurns(2)
        .summarizer(ChatModelSummarizer.builder(chatModel).build())
        .build();
```

```text
压缩前：T1 T2 T3 T4 T5
无摘要：         T4 T5
有摘要：Summary  T4 T5
```

摘要是有损压缩，可能遗漏细节，并产生额外模型调用成本。

## 7. ChatModelSummarizer 参数

| 方法 | 含义 |
|---|---|
| `builder(chatModel)` | 摘要模型 |
| `chatOptions()` | 摘要调用选项 |
| `overlapSize(n)` | 摘要时参考保留窗口开头的事件数量 |
| `systemPrompt()` | 指导摘要模型的系统提示词 |
| `shadowPrompt()` | 摘要轮次中的合成用户消息 |
| `eventFormatter()` | 事件格式化函数 |
| `onSummarizationFailure()` | 摘要失败回调 |
| `build()` | 构建摘要器 |

| 参数 | 作用 |
|---|---|
| `lastTurns(10)` | 保留最近 10 轮原始对话 |
| `summarizer()` | 指定历史消息的摘要生成器 |
| `chatOptions()` | 单独配置摘要模型的调用参数 |
| `overlapSize(2)` | 摘要时额外引用 2 个保留事件，增强上下文连贯性 |
| `systemPrompt()` | 控制摘要生成规则 |
| `shadowPrompt()` | 触发摘要生成的用户消息 |
| `eventFormatter()` | 自定义会话事件转换为摘要输入的格式 |
| `onSummarizationFailure()` | 摘要调用失败或返回空内容时的回调 |
| `asyncCompaction(true)` | 异步执行上下文压缩 |

```java
ChatModelSummarizer.builder(chatModel)
        .overlapSize(2)
        .systemPrompt("请保留关键事实、用户偏好、技术决策和未完成任务，不要编造信息。")
        .shadowPrompt("请总结之前的对话内容。")
        .build();
```

`overlapSize(2)` 是衔接参考事件数，不是额外保留两轮，也不是摘要长度限制。摘要失败行为及回调签名需以实际版本源码为准。

## 8. 压缩边界与结果

- Pinned Events：固定保留的内容，例如某些系统消息、前置消息或已有摘要。
- Covered Events：被压缩覆盖、移出有效视图的事件。
- Preserved Events：原样保留在窗口内的近期事件。
- Summary Events：代表旧历史的合成摘要消息。

压缩不等于物理删除 Event Log。固定事件与摘要可能使实际有效消息数超过窗口参数。

### 手动压缩示例

```java
CompactionResult result = sessionService.compact(
        sessionId,
        new TurnCountTrigger(20),
        WindowCompactionStrategy.builder().lastTurns(10).build()
);
```

前文列出的结果方法包括 `isUnchanged()`、`coveredEvents()`、`pinnedEvents()`、`preservedEvents()`、`summary()`、`tokensEstimatedSaved()`，具体签名请核对实际版本。

## 9. 执行过程示例

```java
.compaction(new TurnCountTrigger(2),
        WindowCompactionStrategy.builder().lastTurns(1).build())
```

| 请求 | 调用完成后轮数（压缩前） | 触发 | 压缩后有效轮次 |
|---|---:|---|---|
| 1 | 1 | 否 | T1 |
| 2 | 2 | 否 | T1、T2 |
| 3 | 3 | 是 | T3 |
| 4 | 2 | 否 | T3、T4 |
| 5 | 3 | 是 | T5 |

这是基于超过阈值才触发、无额外事件的简化推演。

## 10. EventFilter 与 Compaction

| 对比 | EventFilter | Compaction |
|---|---|---|
| 功能 | 读取时过滤 | 改变有效视图 |
| 时机 | 读取历史时 | 满足触发条件时 |
| 摘要 | 不负责 | 可选摘要器 |
| 原始历史 | 不删除 | 不删除 |

Agent 场景应避免随意过滤工具响应，防止破坏工具调用上下文。

## 11. Recall 历史记忆召回

历史移出 Active View 后不代表永久丢失。可通过会话历史检索机制重新获取相关内容。会话关键词搜索与向量语义检索是不同的机制；具体工具注册及查询 API 需参照对应版本的 Recall 文档。

## 12. 推荐配置示例

### 普通聊天

```java
SessionAdvisors.builder(sessionService)
        .compaction(new TurnCountTrigger(20),
                WindowCompactionStrategy.builder().lastTurns(10).build())
        .build();
```

### 控制 Token 成本

```java
SessionAdvisors.builder(sessionService)
        .compaction(TokenCountTrigger.builder().threshold(8000).build(),
                WindowCompactionStrategy.builder().tokenBudget(4000).build())
        .build();
```

### Agent 综合配置

```java
TokenCountEstimator estimator = new JTokkitTokenCountEstimator();
CompactionTrigger trigger = CompositeCompactionTrigger.anyOf(
        new TurnCountTrigger(20),
        TokenCountTrigger.builder().threshold(12000)
                .tokenCountEstimator(estimator).build());

WindowCompactionStrategy strategy = WindowCompactionStrategy.builder()
        .tokenBudget(6000)
        .tokenCountEstimator(estimator)
        .summarizer(ChatModelSummarizer.builder(chatModel)
                .overlapSize(2)
                .systemPrompt("总结关键事实、工具结果、任务进度和未完成事项。")
                .build())
        .build();

ChatClient client = ChatClient.builder(chatModel)
        .defaultAdvisors(SessionAdvisors.builder(sessionService)
                .compaction(trigger, strategy).build())
        .build();
```

这些数值是学习示例，不是生产环境的固定最佳值。

## 13. 常见问题

1. **lastEvents(20) 是最多聊天 20 次吗？** 不是，它是事件窗口参数。
2. **lastTurns(10) 等于 lastEvents(20) 吗？** 仅在每轮恰好两个事件等简化条件下可能等效。
3. **构建策略就会自动压缩吗？** 不会，需要 Advisor 集成或手动调用。
4. **压缩会删除数据库历史吗？** 不会，历史生命周期需要独立管理。
5. **摘要能保证模型永远不忘记吗？** 不能，摘要可能丢失细节。
6. **Token 触发阈值是请求硬上限吗？** 不是，估算及压缩时机均有限制。
7. **触发阈值小于保留窗口会怎样？** 可能反复触发却没有可移出的事件。

## 14. 官方参考文档

- [Spring AI Chat Memory](https://docs.spring.io/spring-ai/reference/api/chat-memory.html)
- [Session Memory](https://docs.spring.io/spring-ai/reference/api/session.html)
- [Compaction](https://docs.spring.io/spring-ai/reference/api/session/compaction.html)
- [ChatClient Integration](https://docs.spring.io/spring-ai/reference/api/session/chat-client.html)
- [WindowCompactionStrategy.Builder Javadoc](https://docs.spring.io/spring-ai/docs/2.1.x/api/org/springframework/ai/session/compaction/WindowCompactionStrategy.Builder.html)

以上链接沿用前文笔记，未在本次文件转换中重新验证。

## 15. 总结

Trigger 决定何时压缩，WindowCompactionStrategy 决定保留多少，Summarizer 决定如何浓缩旧历史，Recall 决定如何重新获取历史。

普通聊天优先考虑 `lastTurns()`；需要控制事件数时考虑 `lastEvents()`；需要控制上下文规模时考虑 `tokenBudget()`。
