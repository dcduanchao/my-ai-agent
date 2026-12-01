# 05 Advisor 责任链

基线：JDK 21 / Spring Boot 4.2.0 / Spring AI 2.1.0。以官方 v2.1.0 标签为依据，不修改 POM。源码已核对，示例及测试尚未运行 Maven。

## 5.1 架构与接口

Advisor 是 ChatClient 层的环绕执行机制，可实现日志、上下文增强、输入校验、Memory、RAG 与工具循环，不等于 Spring AOP 代理，也不是完整 Agent Runtime。

```mermaid
flowchart TD
    C[ChatClient] --> D[DefaultAroundAdvisorChain]
    D --> L[LoggingAdvisor]
    L --> X[ContextAdvisor]
    X --> G[GuardrailAdvisor]
    G --> T[ToolCallingAdvisor]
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
| GuardrailAdvisor（本章） | HIGHEST_PRECEDENCE + 30 |
| Chat Memory 默认 | HIGHEST_PRECEDENCE + 200 |
| ToolCallingAdvisor 默认 | HIGHEST_PRECEDENCE + 300 |
| 两个模型终端 Advisor | LOWEST_PRECEDENCE |

```markdown
| Advisor | Order |
|---|---:|
| LoggingAdvisor（本章） | HIGHEST_PRECEDENCE + 10 |
| ContextAdvisor（本章） | HIGHEST_PRECEDENCE + 20 |
| GuardrailAdvisor（本章） | HIGHEST_PRECEDENCE + 30 |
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
- [GuardrailAdvisor](../../spring-ai/src/main/java/com/dc/advisor/GuardrailAdvisor.java)
- [AdvisorService](../../spring-ai/src/main/java/com/dc/advisor/AdvisorService.java)
- [AdvisorTest](../../spring-ai/src/test/java/com/dc/advisor/AdvisorTest.java)

AdvisorService 仅在 openai profile 启用，默认注册三个 Advisor；示例使用真实 ChatClient 与 Mockito ChatModel，不需要 API Key。测试覆盖顺序、上下文隔离、同步拒绝、流式上下文、流式拒绝及 copy 后缀重复执行。重复执行测试仅模拟后缀重入，不是实际工具调用测试。不新增 HTTP 接口，避免扩大章节范围。

```bash
./mvnw -pl spring-ai -Dtest=AdvisorTest test
./mvnw -pl spring-ai -am verify
```

当前环境确认 JDK 21 可用，但 mvn 未安装，git 访问 GitHub DNS 失败，无法取得可执行工作树和依赖；Maven 编译与测试未执行，不能标记通过。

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

下一章：[Tool Calling](06-tool-calling.md)；先完成本地验证。
