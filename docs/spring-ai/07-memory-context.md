# 07 Memory、Session 与 Context Engineering

基线 JDK 21 / Spring Boot 4.2.0 / Spring AI 2.1.0。官方 v2.1.0 源码核对：传统 ChatMemory、ChatMemoryRepository、MessageWindowChatMemory、MessageChatMemoryAdvisor 等已标记 Deprecated(forRemoval=true)。新 Session 体系为本章重点。新增 BOM 管理的 spring-ai-session-advisor 依赖（传递依赖 spring-ai-session），不改变任何已有版本。OpenAI Starter 本身未直接声明该依赖。当前依赖解析及 Maven 测试未执行。

## 7.1 概念和架构

Memory 决定保留/使用哪些信息，Session 标识持续交互及生命周期，Context 是本轮实际送给模型的信息。完整日志不等于模型上下文。短期消息窗口、长期检索、任务状态、用户偏好应分开治理，不能简单无限追加 Prompt。

```mermaid
flowchart TD
    C[ChatClient] --> T[SessionTurnAdvisor]
    T --> A[ToolCallingAdvisor]
    A --> M[SessionMemoryAdvisor]
    M --> L[ChatModel]
    T --> S[SessionService]
    M --> S
    S --> R[SessionRepository]
    R --> E[Append-only SessionEvent log]
    S --> P[CompactionStrategy]
    E --> V[Active view]
    V --> M
```

| 对比 | 传统 ChatMemory | Session |
|---|---|---|
| 存储 | Message 列表 | SessionEvent 日志 |
| 写入 | 读取、裁剪、覆盖 | 追加事件 |
| 窗口 | 删除旧记忆 | 读取过滤或活动视图 |
| 生命周期 | conversationId | id、TTL、metadata |
| 工具循环 | 默认外层 | Memory 默认内层 |

```markdown
| 对比 | 传统 ChatMemory | Session |
|---|---|---|
| 存储 | Message 列表 | SessionEvent 日志 |
| 写入 | 读取、裁剪、覆盖 | 追加事件 |
| 窗口 | 删除旧记忆 | 读取过滤或活动视图 |
| 生命周期 | conversationId | id、TTL、metadata |
| 工具循环 | 默认外层 | Memory 默认内层 |
```

## 7.2 传统 Memory 源码（迁移对比）

ChatMemory 定义 add/get/clear，CONVERSATION_ID 为 chat_memory_conversation_id。ChatMemoryRepository 提供 findConversationIds、findByConversationId、saveAll、deleteByConversationId。InMemoryChatMemoryRepository 用 ConcurrentHashMap 保存不可修改列表快照，读取返回副本；read-modify-write 整体不原子。

MessageWindowChatMemory 默认 maxMessages=20，add 读取旧列表、process、saveAll。新 SystemMessage 替换旧 SystemMessage；超限时保留系统消息并将非系统裁剪位置向后对齐 USER 开头，避免孤立回复；极端系统消息数量可能超过上限。消息数不是轮数或 token 数，裁剪后的历史无法从该仓库恢复。

MessageChatMemoryAdvisor.before 读取历史、检查是否已完整存在于 Prompt、合并消息、将首个系统消息移到首位，保存末尾 user/tool message；after 保存 assistant。流式重写 adviseStream，使用 ChatClientMessageAggregator 聚合后保存，而不是每个 chunk 保存。默认 Order 为 HIGHEST_PRECEDENCE+200，在工具循环外，通常不能捕获每轮中间工具结果。ChatMemoryAutoConfiguration 在缺少相应 bean 时提供内存 repository 和窗口 memory。本章 LegacyMemoryTest 仅用于迁移比较。

## 7.3 Session 核心抽象

```mermaid
classDiagram
    class Session {
        +id() String
        +createdAt() Instant
        +expiresAt() Instant
        +metadata() Map
    }
    class SessionEvent {
        +getId() String
        +getSessionId() String
        +getType() EventType
        +getMessage() Message
        +getPayload() Map
        +isSynthetic() boolean
    }
    class SessionService {
        <<interface>>
        +create(request) Session
        +findOrCreate(request) Session
        +appendEvent(event)
        +getEvents(id,filter) List
        +getActiveMessages(id) List
        +compact(id,trigger,strategy) CompactionResult
    }
    SessionService <|.. DefaultSessionService
    SessionRepository <|.. InMemorySessionRepository
    DefaultSessionService --> SessionRepository
    SessionRepository --> Session
    SessionRepository --> SessionEvent
```

Session 记录 id、createdAt、expiresAt、metadata。SessionEvent 包含 id、sessionId、timestamp、type、可选 message、payload、metadata；EventType.MESSAGE 必须携带消息，COMPACTION 记录边界，自定义类型可表达非消息事件。SessionService 管理生命周期、追加、查询、压缩，SessionRepository 提供 saveIfAbsent、appendEvents(expectedVersion)、getEventVersion 等存储能力。InMemorySessionRepository 使用 ConcurrentHashMap 和每会话 SessionData，通过 compute 进行更新；版本检查不等同于整个用户回合的串行事务。

DefaultSessionService.create 默认 TTL 60 天，saveIfAbsent 防止覆盖已存在 session；findOrCreate 处理创建竞争。默认拒绝直接存储 SystemMessage，推荐每次通过可信配置传入；allowSystemMessages(true) 可显式开启。TTL 不等于后台自动清理，需要应用安排 deleteExpiredSessions。SessionServiceAutoConfiguration 需要单一候选 SessionRepository 且无 SessionService，可应用 decorators；本章显式构建，不依赖自动装配。

## 7.4 Session Advisor 与工具循环

SessionAdvisors.builder(service).build() 组合 SessionTurnAdvisor 和 SessionMemoryAdvisor。SessionAdvisors.session(id) 将 ID 写入 Advisor Context。缺失或空白 ID 时 SessionContexts.sessionId 报错。可配置 metadata，但不能由客户端自行声明身份或权限。

```mermaid
sequenceDiagram
    participant U as Application
    participant T as SessionTurnAdvisor
    participant A as ToolCallingAdvisor
    participant M as SessionMemoryAdvisor
    participant S as SessionService
    participant L as ChatModel
    U->>T: sessionId + request
    T->>S: findOrCreate
    T->>A: nextCall
    A->>M: copy chain / round 1
    M->>S: read active events / append user
    M->>L: prompt
    L-->>M: tool call
    M->>S: append assistant tool call
    M-->>A: response
    A->>A: execute tool
    A->>M: copy chain / round 2
    M->>S: append tool result
    M->>L: augmented prompt
    L-->>M: final answer
    M->>S: append assistant
    M-->>A: final response
    A-->>T: response
    T->>S: optional compaction
    T-->>U: answer
```

SessionTurnAdvisor.DEFAULT_ORDER = HIGHEST_PRECEDENCE+200，ToolCallingAdvisor.DEFAULT_ORDER = +300，SessionMemoryAdvisor.DEFAULT_ORDER = +1000。新 Memory 位于工具循环内部，每次模型迭代都执行。DefaultChatClient 自动注册工具 Advisor 时检测下游 MemoryAdvisor，关闭内部 conversationHistoryEnabled，仍保留完整轮历史供工具计数；显式注册工具 Advisor 时应自己检查历史策略。SessionTurnAdvisor 负责创建 session、修复未回答的工具请求、特殊结束（returnDirect/limit）结果保存及可选压缩；修复并不代表实际执行工具，审批恢复仍需应用管理。

SessionMemoryAdvisor.before：读取 active events，合并请求 EventFilter；必要时单独读取最新存储的系统提示；PromptHistory 计算历史后缀与当前请求前缀重叠，避免重复；系统消息置顶并按文本去重；移除历史中不配对的 tool call/result；保存当前请求尾部 user 或 tool response，事件 ID 写入 context。after 保存 assistant generations，返回 response event IDs。流式使用 ContextSnapshot 恢复调用方上下文，在 scheduler 上执行读写，聚合后保存 assistant；取消/失败可能留下未完成回合，不保证回滚。

## 7.5 Context Engineering 与压缩

EventFilter 是读取侧：all、active、lastN、eventTypes、messageTypes、excludeSynthetic。lastN 遇到非 USER 开始时向前补齐至轮起点，可能多于 N，且读取不删除日志。MessageFilter 是写入侧：默认 skipEmptyMessages，可 and/or/negate；工具请求/结果强制保存以维持协议。PromptHistory 清理无对应工具消息时仅影响模型输入，不修改日志。

```java
List<SessionEvent> events = sessions.getEvents(sessionId, EventFilter.lastN(8));
```

Compaction 将旧轮次从活动视图移除（可摘要），原日志保留供搜索。TurnCountTrigger(maxTurns) 在轮数大于阈值时触发；TokenCountTrigger.builder().threshold(n).build() 使用 token 估计。WindowCompactionStrategy 支持 lastEvents、lastTurns、tokenBudget，保留最新完整轮、固定系统配置及必要摘要；预算只是估算而非硬上限。ChatModelSummarizer 可用 priorSummary、covered、overlap 生成滚动摘要；失败或空摘要不改变视图，摘要模型额外消耗 token，不能无条件信任摘要内容。

```java
CompactionResult result = sessions.compact(sessionId,
        new TurnCountTrigger(2),
        WindowCompactionStrategy.builder().lastTurns(1).build());
```

```mermaid
flowchart LR
    L[完整事件日志] --> T{Trigger}
    T -->|触发| W[WindowCompactionStrategy]
    W --> B[追加 CompactionBoundary 与可选摘要]
    B --> V[Active view: pinned + summary + preserved + new]
    L --> R[原事件仍可查询]
```

DefaultSessionService.compact 先读取版本、边界、active view；触发后计算策略，appendEvents(expectedVersion) 原子追加边界/摘要；并发新增事件可有限次数 rebase，其他压缩导致边界变化则放弃过期结果。压缩不等于删除数据。生产需要独立保留期、授权、脱敏、审计、删除、每 session 并发控制。Token 总预算应包括系统指令、工具 schema、历史、RAG、当前请求、模型输出预留，不能只限制消息数。

## 7.6 实战及测试

- [SessionMemoryService](../../spring-ai/src/main/java/com/dc/memory/SessionMemoryService.java)：openai profile，独立内存 SessionService，7 天 TTL、读取窗口 lastN(8)、同步/流式、history、activeMessages、clear。示例不新增 REST 接口，避免暴露未鉴权的会话管理。
- [SessionMemoryTest](../../spring-ai/src/test/java/com/dc/memory/SessionMemoryTest.java)：真实 SessionAdvisors、SessionService、Repository、ChatClient、ToolCallingAdvisor，Mockito ChatModel。覆盖会话重放及隔离、删除、流式聚合、读取窗口、压缩保留原日志、工具调用中间事件、默认系统消息策略，共 6 项。
- [LegacyMemoryTest](../../spring-ai/src/test/java/com/dc/memory/LegacyMemoryTest.java)：传统窗口保留系统及完整轮次，共 1 项。所有测试均为离线设计，不调用收费模型。

```bash
./mvnw -pl spring-ai -Dtest=SessionMemoryTest,LegacyMemoryTest test
./mvnw -pl spring-ai -am verify
```

本次实际环境检查：JDK 21.0.12.1，mvn 不在 PATH，git ls-remote GitHub DNS 解析失败，未取得可执行工作树及依赖。第七章与第六章 Maven 验证均未执行，不标记通过。未验证 JDBC 持久化、真实模型、摘要模型质量、并发回合及审批恢复。

## 7.7 IDEA Debug

从 historyIsReplayedAndSessionsAreIsolated 开始：DefaultChatClientRequestSpec.buildAdvisorChain -> SessionTurnAdvisor.adviseCall -> DefaultSessionService.create/findOrCreate -> ToolCallingAdvisor.adviseCall -> SessionMemoryAdvisor.before -> PromptHistory.prompt/overlap -> ChatModelCallAdvisor.adviseCall -> SessionMemoryAdvisor.after -> InMemorySessionRepository.appendEvent。检查 sessionId、events、prompt.instructions、event IDs。流式断点 SessionMemoryAdvisor.adviseStream、ChatClientMessageAggregator；工具循环断点 ToolCallingAdvisor.copy(this)、DefaultToolCallingManager.executeToolCalls、PromptHistory.withoutOrphanToolMessages；压缩断点 DefaultSessionService.compact、WindowCompactionStrategy.rawCut、CompactionBoundary.project。

## 7.8 官方源码

- [ChatMemory](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/memory/ChatMemory.java)
- [ChatMemoryRepository](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/memory/ChatMemoryRepository.java)
- [InMemoryChatMemoryRepository](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/memory/InMemoryChatMemoryRepository.java)
- [MessageWindowChatMemory](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/memory/MessageWindowChatMemory.java)
- [MessageChatMemoryAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/MessageChatMemoryAdvisor.java)
- [Session](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/Session.java)
- [SessionEvent](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/SessionEvent.java)
- [SessionService](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/SessionService.java)
- [SessionRepository](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/SessionRepository.java)
- [DefaultSessionService](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/DefaultSessionService.java)
- [InMemorySessionRepository](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/InMemorySessionRepository.java)
- [EventFilter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/EventFilter.java)
- [MessageFilter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/MessageFilter.java)
- [WindowCompactionStrategy](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/compaction/WindowCompactionStrategy.java)
- [TurnCountTrigger](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/compaction/TurnCountTrigger.java)
- [TokenCountTrigger](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/compaction/TokenCountTrigger.java)
- [CompactionBoundary](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/compaction/CompactionBoundary.java)
- [ChatModelSummarizer](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-session/src/main/java/org/springframework/ai/session/compaction/ChatModelSummarizer.java)
- [SessionAdvisors](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-session-advisor/src/main/java/org/springframework/ai/session/advisor/SessionAdvisors.java)
- [SessionTurnAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-session-advisor/src/main/java/org/springframework/ai/session/advisor/SessionTurnAdvisor.java)
- [SessionMemoryAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-session-advisor/src/main/java/org/springframework/ai/session/advisor/SessionMemoryAdvisor.java)
- [PromptHistory](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-session-advisor/src/main/java/org/springframework/ai/session/advisor/PromptHistory.java)
- [SessionContexts](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-session-advisor/src/main/java/org/springframework/ai/session/advisor/SessionContexts.java)

下一章：[Embedding / Vector Store / RAG](08-embedding-vector-store-rag.md)。
