# 05 Advisor 责任链

基线为 JDK 21、Spring Boot 4.2.0 和 Spring AI 2.1.0。源码按官方 v2.1.0 标签核对。

## 5.1 架构与接口

Advisor 是 Spring AI ChatClient 层提供的请求与响应拦截、增强及执行控制机制。

如果你熟悉 Spring MVC 的 Filter、Interceptor、Spring AOP，以及 Spring Security 的 FilterChain，那么理解 Advisor 会相对容易

Advisor 是 ChatClient 层的环绕执行机制，可实现日志、上下文增强、输入校验、Memory、RAG 与工具循环，不等于 Spring AOP 代理，也不是完整 Agent Runtime。

```mermaid
flowchart TD
    C[ChatClient] --> D[DefaultAroundAdvisorChain]
    D --> L[LoggingAdvisor]
    L --> X[ContextAdvisor]
    X -->|同步| G[GuardrailAdvisor]
    X -->|流式| K[StreamChunkLoggingAdvisor]
    K --> G
    G --> S[PromptStyleAdvisor]
    S --> U[TokenUsageAdvisor]
    U --> F[ResponseFooterAdvisor]
    F --> T[ToolCallingAdvisor]
    T --> M[ChatModelCallAdvisor / ChatModelStreamAdvisor]
    M --> P[ChatModel]
```

```mermaid
classDiagram
    Ordered <|-- Advisor
    Advisor <|-- CallAdvisor
    Advisor <|-- StreamAdvisor
    CallAdvisor <|-- BaseAdvisor
    StreamAdvisor <|-- BaseAdvisor
    CallAdvisor <|.. ToolCallingAdvisor
    StreamAdvisor <|.. ToolCallingAdvisor
    ToolAdvisor <|.. ToolCallingAdvisor
    CallAdvisor <|.. ChatModelCallAdvisor
    StreamAdvisor <|.. ChatModelStreamAdvisor
    AdvisorChain <|-- CallAdvisorChain
    AdvisorChain <|-- StreamAdvisorChain
    CallAdvisorChain <|-- BaseAdvisorChain
    StreamAdvisorChain <|-- BaseAdvisorChain
    BaseAdvisorChain <|.. DefaultAroundAdvisorChain
```

Advisor extends Ordered，定义 getName()，getOrder() 继承自 Ordered。CallAdvisor.adviseCall(request, chain) 返回 ChatClientResponse；StreamAdvisor.adviseStream(request, chain) 返回 Flux<ChatClientResponse>。BaseAdvisor 是接口，不是抽象类，结合模板方法与责任链：before -> nextCall -> after。默认 getName() 返回简单类名。

流式 BaseAdvisor 使用 Mono.just、publishOn(getScheduler())、map(before)、flatMapMany(nextStream)，默认 boundedElastic；响应仅在 AdvisorUtils.onFinishReason() 为 true 时执行 after（至少一个 generation 的 metadata.finishReason 非空白），并非完整响应聚合或 onComplete。错误包装为 IllegalStateException("Stream processing failed", cause)。同步异常时 after 不执行。若要统计结束、取消、失败，流式应使用 doFinally；不可把终止块当作完整文本审核。

## 5.2 Chain 与顺序

AdvisorChain 提供 getObservationRegistry()（默认 NOOP）。CallAdvisorChain 提供 nextCall、getCallAdvisors、copy(CallAdvisor after)，StreamAdvisorChain 提供相应流式方法。BaseAdvisorChain 继承两者，并提供 builder、mutate。

DefaultAroundAdvisorChain 保存 originalCallAdvisors/originalStreamAdvisors（List.copyOf 的初始快照）及 callAdvisors/streamAdvisors（ConcurrentLinkedDeque 的待执行队列）。Builder.pushAll 根据 instanceof 分流，push 后 OrderComparator.sort，再 addLast 重建。较小 Order 先进入、后返回；同 Order 不依赖注册先后，因为 push 会反转输入。不要使用 LOWEST_PRECEDENCE 与终端节点竞争。

| Advisor | Order |
|---|---:|
| LoggingAdvisor（本章） | HIGHEST_PRECEDENCE + 10 |
| ContextAdvisor（本章） | HIGHEST_PRECEDENCE + 20 |
| StreamChunkLoggingAdvisor（仅流式） | HIGHEST_PRECEDENCE + 25 |
| GuardrailAdvisor（本章） | HIGHEST_PRECEDENCE + 30 |
| PromptStyleAdvisor（本章） | HIGHEST_PRECEDENCE + 40 |
| TokenUsageAdvisor（本章） | HIGHEST_PRECEDENCE + 50 |
| ResponseFooterAdvisor（本章） | HIGHEST_PRECEDENCE + 60 |
| Chat Memory 默认 | HIGHEST_PRECEDENCE + 200 |
| ToolCallingAdvisor 默认 | HIGHEST_PRECEDENCE + 300 |
| 两个模型终端 Advisor | LOWEST_PRECEDENCE |

```markdown
| Advisor | Order |
|---|---:|
| LoggingAdvisor（本章） | HIGHEST_PRECEDENCE + 10 |
| ContextAdvisor（本章） | HIGHEST_PRECEDENCE + 20 |
| StreamChunkLoggingAdvisor（仅流式） | HIGHEST_PRECEDENCE + 25 |
| GuardrailAdvisor（本章） | HIGHEST_PRECEDENCE + 30 |
| PromptStyleAdvisor（本章） | HIGHEST_PRECEDENCE + 40 |
| TokenUsageAdvisor（本章） | HIGHEST_PRECEDENCE + 50 |
| ResponseFooterAdvisor（本章） | HIGHEST_PRECEDENCE + 60 |
| Chat Memory 默认 | HIGHEST_PRECEDENCE + 200 |
| ToolCallingAdvisor 默认 | HIGHEST_PRECEDENCE + 300 |
| 两个模型终端 Advisor | LOWEST_PRECEDENCE |
```

## 5.3 nextCall / nextStream 源码

nextCall 先校验 request 和队列非空，再 pop 一个 Advisor，建立 AdvisorObservationContext（name、request、order），通过 Micrometer observation.observe 调用 advisor.adviseCall(request,this)，保存响应。每个 Advisor 自己决定是否继续。链空则抛 IllegalStateException。

nextStream 使用 Flux.deferContextual，在订阅时 pop，从 Reactor Context 获取父 Observation，启动本层 observation，defer 调用 adviseStream，doOnError 记录异常，doFinally 停止 observation，contextWrite 传递父子关系。ChatClientMessageAggregator 聚合用于 observation 回调，不能据此认为调用者只收到完整文本。链空则产生 Flux.error。

```mermaid
sequenceDiagram
    participant C as ChatClient
    participant Q as AdvisorChain
    participant A as Advisor A
    participant B as Advisor B
    participant M as Model Advisor
    C->>Q: nextCall(request)
    Q->>A: pop / adviseCall
    A->>A: before
    A->>Q: nextCall
    Q->>B: pop / adviseCall
    B->>Q: nextCall
    Q->>M: pop / adviseCall
    M-->>B: response
    B-->>A: after / response
    A-->>C: after / response
```

链状态会消耗，不能把同一个 chain 或 response spec 当成可重复使用的请求对象。每次调用应创建新 RequestSpec。Builder.build 将 deque 交给 chain，不应反复使用同一个 builder 生成相互独立的链。mutate 使用初始快照构造新 Builder，并保留 observation 配置。

## 5.4 Context

ChatClientRequest(Prompt, Map context) 和 ChatClientResponse(ChatResponse, Map context) 是 record，但 Map 并非深度不可变。mutate 创建新的 Map 容器；request 还 copy Prompt，response 保留原 ChatResponse 引用。Map 值仍可能共享。业务上下文和 Prompt、ToolContext、Reactor Context 是不同概念，不能将密钥或不可信内容自动注入模型。ChatModelCallAdvisor 和 ChatModelStreamAdvisor 将 request.context 复制到响应 Builder。使用命名空间 key，按请求构造数据，不存入单例字段。

本章 ContextAdvisor 写入随机 trace ID，测试返回及跨请求隔离；不声明它是 Micrometer trace ID，也不自动写入 Prompt。LoggingAdvisor 只记录耗时与流终止信号，不记录正文。GuardrailAdvisor 仅演示输入长度与空白校验，不是生产内容安全方案，不覆盖历史消息、工具结果或流式输出。

## 5.5 递归、copy 与 ToolCallingAdvisor

copy(after) 在初始有序 List 中 indexOf(after)，取后续 subList 并用新 Builder 建链，保留 ObservationRegistry 和 convention；不存在该节点抛 IllegalArgumentException。copy 不等于复制当前已消费的队列。每轮独立 copy(this) 才能重放后缀，不会重跑外层。不要直接对同一队列连续 nextCall 两次来实现重试。

DefaultChatClientRequestSpec.buildAdvisorChain 先 autoRegisterToolCallingAdvisor，再 validateSingleToolAdvisor，最后添加两个模型终端 Advisor。自动注册不要求初始已有工具，支持动态注入；显式禁用或存在 ToolAdvisor 则跳过，超过一个 ToolAdvisor 报错。若下游 MemoryAdvisor 的 order 大于配置的工具 Advisor order，则自动注册实例关闭内部历史转发（仍保留完整本轮历史供工具管理器判断限制）。

ToolCallingAdvisor 直接实现 CallAdvisor、StreamAdvisor、ToolAdvisor。若 options 不是 ToolCallingChatOptions 则 nextCall/nextStream 直接透传。同步 adviseCall 使用 do-while：初始化 -> doBeforeCall -> chain.copy(this).nextCall -> doAfterCall -> 判断工具调用 -> ToolCallingManager.executeToolCalls -> 更新 history -> 下一轮；遇到 returnDirect、工具次数超限、等待确认或没有工具调用时结束，并累积 usage。流式 adviseStream 通过 defer 创建订阅局部 accumulator，internalStream 建请求及复制后缀，streamWithToolCallResponses 聚合每轮响应，concatWith 延迟调用 handleToolCallRecursion，阻塞工具执行在 boundedElastic 上，必要时递归 internalStream；普通工具调用块被过滤，等待审批块例外。流式可能已经输出部分文本，不能承诺事后审核能撤回。

```mermaid
flowchart TD
    A[ToolCallingAdvisor] --> B[copy this 后缀链]
    B --> C[ChatModel]
    C --> D{需要工具执行}
    D -->|否| E[返回响应]
    D -->|是| F[ToolCallingManager]
    F --> G{直接返回 / 超限 / 审批暂停}
    G -->|是| E
    G -->|否| H[更新对话历史]
    H --> B
```

外层 Advisor 通常每次用户请求执行一次，内层 Advisor 每次工具迭代执行。此处的同步循环和流式递归不同于普通 nextCall 的嵌套调用。工具注册、权限、审批与预算将在第六章深入；工具副作用需幂等及授权。

## 5.6 实战与测试

- [LoggingAdvisor](../../spring-ai/src/main/java/com/dc/advisor/LoggingAdvisor.java)
- [ContextAdvisor](../../spring-ai/src/main/java/com/dc/advisor/ContextAdvisor.java)
- [StreamChunkLoggingAdvisor](../../spring-ai/src/main/java/com/dc/advisor/StreamChunkLoggingAdvisor.java)
- [GuardrailAdvisor](../../spring-ai/src/main/java/com/dc/advisor/GuardrailAdvisor.java)
- [PromptStyleAdvisor](../../spring-ai/src/main/java/com/dc/advisor/PromptStyleAdvisor.java)
- [TokenUsageAdvisor](../../spring-ai/src/main/java/com/dc/advisor/TokenUsageAdvisor.java)
- [ResponseFooterAdvisor](../../spring-ai/src/main/java/com/dc/advisor/ResponseFooterAdvisor.java)
- [AdvisorService](../../spring-ai/src/main/java/com/dc/advisor/AdvisorService.java)
- [AdvisorController](../../spring-ai/src/main/java/com/dc/advisor/controller/AdvisorController.java)
- [AdvisorTest](../../spring-ai/src/test/java/com/dc/advisor/AdvisorTest.java)

AdvisorController 和 AdvisorService 随 `openai` profile 启用。同步请求经过六个自定义 Advisor，流式请求还经过 StreamChunkLoggingAdvisor。在 `spring-ai/application-local.properties` 或环境变量中配置 `OPENAI_API_KEY` 后，在 PowerShell 中从仓库根目录启动应用。

```powershell
.\mvnw.cmd -pl spring-ai spring-boot:run "-Dspring-boot.run.profiles=openai"
```

在另一个 PowerShell 窗口发送同步请求。

```powershell
$body = [Text.Encoding]::UTF8.GetBytes('{"message":"你好"}')
Invoke-RestMethod -Method Post -Uri http://localhost:9090/api/advisor/chat -ContentType 'application/json; charset=utf-8' -Body $body
```

通过长度校验后，`PromptStyleAdvisor.before` 使用 `Prompt.augmentSystemMessage` 在已有系统消息末尾追加“请先给出结论，再用简短的示例解释。”。请求没有系统消息时，框架会创建一条。用户原文保留在用户消息中，两个接口共用这条规则。

响应中的 `content` 是模型回复，`traceId` 来自 `ContextAdvisor`。`TokenUsageAdvisor` 从 `ChatResponse.getMetadata().getUsage()` 读取供应商报告的用量并写入响应上下文。下面是一个同步响应示例。

```json
{
  "content": "接口定义了一组行为。例如，Runnable 定义了 run() 方法。\n\n【回答完毕】",
  "traceId": "ac93f46c-f35c-4d1b-b417-b79bc94592dc",
  "usage": {"promptTokens": 28, "completionTokens": 17, "totalTokens": 45, "cacheReadInputTokens": 0}
}
```

`ResponseFooterAdvisor.after()` 逐个检查候选回复。当结束原因为正常完成（如 OpenAI 的 `stop`）且消息没有工具调用时，通过 `AssistantMessage.mutate().part(...)` 追加“【回答完毕】”。流式调用可以先收到正文，再从结束块收到标记。若模型省略结束原因，或因 token 上限截断，则返回原文。可以在 `after()` 设置断点，对比模型原始消息和接口返回的 `content`。

`promptTokens` 包含系统提示词的消耗，`completionTokens` 表示模型输出消耗。本地追加的结束标记不产生模型 token 费用。按供应商定价估算费用时，输入和输出分别乘以对应单价。如果命中缓存，`cacheReadInputTokens` 是输入 token 的子集，按供应商的缓存费率核算。接口返回计量数据，实际金额由模型、币种和价目表决定。

流式接口逐块读取 usage，以覆盖独立于正文和 finishReason 的用量块。客户端按 `traceId` 取最新的有效用量快照；重复上报的累计值只取一次。缺少用量时 `usage` 为空。供应商可能只在末尾上报，提前取消的请求可能拿不到最终用量。

```bash
curl -N http://localhost:9090/api/advisor/stream -H 'Content-Type: application/json' -d '{"message":"你好"}'
```

### 在 IDEA 中逐块查看响应

运行 `AdvisorTest.logsEachStreamChunkAsItArrives()`。测试会打开逐块 DEBUG 日志，使用模拟模型依次返回两段正文、结束块和用量块。每收到一块就会在控制台打印一行，同一请求的日志共享 traceId。要逐步调试，在 `StreamChunkLoggingAdvisor.logChunk()` 中的 `log.debug(...)` 行设置断点，每次继续执行就能看到下一块。

查看真实模型时，在 IDEA 的启动配置中向 Program arguments 加入以下参数，再调用流式接口。

```text
--logging.level.com.dc.advisor.StreamChunkLoggingAdvisor=DEBUG
```

日志中的 `content` 是当前即将发送给客户端的增量正文，块序号从 1 开始。模型决定每次输出的文本长度和上报用量的时机。

离线测试使用真实 ChatClient 和 Mockito ChatModel，覆盖执行顺序、上下文隔离、同步拒绝、流式上下文、流式拒绝及 copy 后缀重复执行。

```bash
./mvnw -pl spring-ai -Dtest=AdvisorTest test
./mvnw -pl spring-ai -am verify
```

本次在 JDK 21 下直接运行 Wrapper 配置版本的 Maven 3.10.2，`-pl spring-ai -am verify` 通过。23 项测试全部通过，其中 10 项为 Advisor 测试，包含逐块日志、正常结束、截断以及 SSE 正文、结束块和用量块的处理。Windows 的 `mvnw.cmd` 在定位本地缓存时启动失败。

## 5.7 IDEA Debug

使用 Maven Download Sources 后在 AdvisorTest 的测试方法以 Debug 启动。同步断点：DefaultChatClientRequestSpec.call -> buildAdvisorChain -> DefaultAroundAdvisorChain.Builder.pushAll/reOrder -> DefaultChatClientUtils.toChatClientRequest -> DefaultCallResponseSpec.doGetObservableChatClientResponse -> DefaultAroundAdvisorChain.nextCall -> 各 adviseCall/before/after -> ChatModelCallAdvisor.adviseCall -> model.call。观察 originalCallAdvisors、callAdvisors.size、request.context、advisor.getOrder。流式从 DefaultStreamResponseSpec.doGetObservableFluxChatResponse 进入 nextStream，观察订阅线程、finishReason、取消信号。工具循环用第六章真实工具例子在 ToolCallingAdvisor.adviseCall、internalStream、handleToolCallRecursion 及 copyAdvisorsAfter 下断点。普通 mock ChatOptions 测试仅会透传工具 Advisor。

## 5.8 官方源码

- [Advisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/Advisor.java)
- [CallAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/CallAdvisor.java)
- [StreamAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/StreamAdvisor.java)
- [BaseAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/BaseAdvisor.java)
- [AdvisorChain](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/AdvisorChain.java)
- [CallAdvisorChain](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/CallAdvisorChain.java)
- [StreamAdvisorChain](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/StreamAdvisorChain.java)
- [BaseAdvisorChain](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/api/BaseAdvisorChain.java)
- [DefaultAroundAdvisorChain](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/DefaultAroundAdvisorChain.java)
- [AdvisorUtils](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/AdvisorUtils.java)
- [ToolCallingAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ToolCallingAdvisor.java)
- [ChatModelCallAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ChatModelCallAdvisor.java)
- [ChatModelStreamAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ChatModelStreamAdvisor.java)
- [ChatClientRequest](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/ChatClientRequest.java)
- [ChatClientResponse](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/ChatClientResponse.java)
- [DefaultChatClient](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/DefaultChatClient.java)

下一章：[Tool Calling](06-tool-calling.md)。
