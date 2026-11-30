# 03 Spring AI 自动装配与 ChatModel 实战

基线：JDK 21 / Spring Boot 4.2.0 / Spring AI 2.1.0。首个厂商选择 OpenAI Chat Completions；通过 openai profile 显式启用，默认不访问模型。

## 1. Starter 与自动装配

在 POM 引入 spring-ai-starter-model-openai，由现有 BOM 管理版本。执行 `./mvnw -pl spring-ai dependency:tree -Dincludes=org.springframework.ai` 检查实际依赖。

Spring Boot 从各 JAR 的 META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports 发现候选配置。Spring AI v2.1.0 的 OpenAI 自动装配清单包含 Chat、Responses、Embedding 等配置。

```mermaid
flowchart TD
    Starter[OpenAI Starter] --> Imports[AutoConfiguration.imports]
    Imports --> Conditions[检查模型属性和 Bean 条件]
    Conditions --> Properties[绑定 CommonProperties / ChatProperties]
    Properties --> Details[OpenAiConnectionDetails 与连接参数解析]
    Details --> SDK[创建同步与异步 OpenAI SDK Client]
    SDK --> Model[OpenAiChatModel Bean]
    Model --> Service[构造器注入 ChatModelService]
```

v2.1.0 源码 OpenAiChatAutoConfiguration：
- @AutoConfiguration 注册自动装配。
- @EnableConfigurationProperties 绑定 OpenAiCommonProperties 和 OpenAiChatProperties。
- @Import 引入 OpenAiConnectionDetailsConfiguration。
- 类级条件检查 spring.ai.model.chat=openai（缺省匹配）；方法级条件检查 chat.api=chat-completions（缺省匹配），并在已有相应 Bean 时退让。
- openAiChatModel(...) 通过 OpenAiAutoConfigurationUtil.resolveCommonProperties 解析连接，创建 OpenAIClient / OpenAIClientAsync，通过 builder 组合 options、ToolCallingManager、ObservationRegistry 等。
- 自定义 ConnectionDetails 可覆盖公共连接配置，模型级连接覆盖优先。具体优先级参见官方 OpenAI 文档。

## 2. 配置变化

1.x 常用 spring.ai.openai.chat.options.model；2.x 使用 spring.ai.openai.chat.model，不带 options。实际配置见 spring-ai/src/main/resources/application-openai.properties。默认 application.properties 禁用各模型种类，避免无密钥启动失败。

```bash
export OPENAI_API_KEY='替换为实际密钥'
export OPENAI_MODEL=gpt-4o-mini
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai
```

Windows PowerShell 使用 $env:OPENAI_API_KEY 和 mvnw.cmd。兼容服务可设置 OPENAI_BASE_URL，通常包含 /v1，具体取决于服务端；模型名称也应按服务修改。真实调用可能计费。不要提交密钥。

## 3. 核心 API

ChatModel 继承 Model<Prompt, ChatResponse> 和 StreamingChatModel。call(Prompt) 返回 ChatResponse，stream(Prompt) 返回 Flux<ChatResponse>。便捷 call(String) 构造 UserMessage 和 Prompt，取首个 Generation 的文本。getOptions() 取代已废弃的 getDefaultOptions()。

Prompt 包含消息及可选模型参数；SystemMessage 约束行为，UserMessage 表达用户任务，AssistantMessage 保存模型输出。ChatResponse 包含 Generation 列表及响应元数据；Usage 表示输入/输出/总 Token（取决于厂商返回）。

v2.1.0 OpenAiChatModel.buildRequestPrompt：Prompt 未提供 options 时使用模型默认 options；提供时直接使用该 Prompt。直接调用 ChatModel 时不要假设局部参数自动与默认参数合并，应使用正确的厂商 options 类型及完整配置。本文示例让模型使用默认 options。

## 4. 项目实战

- [ChatModelService](../../spring-ai/src/main/java/com/dc/chatmodel/service/ChatModelService.java)：构建 Prompt、同步文本、完整响应、流式文本。
- [ChatModelController](../../spring-ai/src/main/java/com/dc/chatmodel/controller/ChatModelController.java)：POST JSON、原始响应和 SSE。
- [ChatModelServiceTest](../../spring-ai/src/test/java/com/dc/chatmodel/service/ChatModelServiceTest.java)：Mockito 模拟模型，不访问真实 API。

```bash
curl http://localhost:9090/actuator/health
curl -X POST http://localhost:9090/api/chat-model/chat -H 'Content-Type: application/json' -d '{"message":"什么是虚拟线程？"}'
curl -X POST http://localhost:9090/api/chat-model/response -H 'Content-Type: application/json' -d '{"message":"介绍 Spring AI"}'
curl -N -X POST http://localhost:9090/api/chat-model/stream -H 'Content-Type: application/json' -d '{"message":"介绍 Java Agent"}'
```

同步返回 content；response 为学习观察用完整框架对象（不建议生产直接暴露供应商元数据）；SSE 每个事件携带文本增量。流式块可能无文本，不能假设 getResult() 始终非空；不要过滤空白字符导致拼接错误。Flux 不应在 Controller 内 block 或 subscribe，交由 MVC 异步响应处理。SSE 不等于必须使用 WebFlux 服务端。

## 5. 源码分析（已查阅 v2.1.0 标签）

```mermaid
sequenceDiagram
    participant S as ChatModelService
    participant M as OpenAiChatModel
    participant SDK as OpenAIClient
    participant LLM as OpenAI API
    S->>M: call(Prompt)
    M->>M: buildRequestPrompt / verifyPromptChatOptions
    M->>M: internalCall / createRequest
    M->>SDK: chat().completions().withRawResponse().create(...)
    SDK->>LLM: HTTP request
    LLM-->>SDK: completion
    SDK-->>M: raw response
    M->>M: parse / toChatResponse
    M-->>S: ChatResponse
```

同步 internalCall 在 observation 中发起请求，解析 completion 及 rate-limit 头，通过 toChatResponse 转换 choices 和 usage。没有 choices 时返回空结果列表。

流式 stream 同样构建和校验 Prompt，internalStream 使用 Flux.deferContextual 延迟执行，streamChunks 通过异步 SDK createStreaming 将 chunk 转成 Flux；取消订阅时关闭 SDK 流；toStreamedChatResponses 转换分块，MessageAggregator 为观测汇总响应。流式工具参数可能存在 partial parts，本文只输出文本，不执行工具。

源码入口：
- [ChatModel.java](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/model/ChatModel.java)
- [OpenAiChatAutoConfiguration.java](https://github.com/spring-projects/spring-ai/blob/v2.1.0/auto-configurations/models/spring-ai-autoconfigure-model-openai/src/main/java/org/springframework/ai/model/openai/autoconfigure/OpenAiChatAutoConfiguration.java)
- [OpenAiChatModel.java](https://github.com/spring-projects/spring-ai/blob/v2.1.0/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatModel.java)
- [官方配置文档](https://docs.spring.io/spring-ai/reference/api/chat/openai-chat.html)
- [2.1.0 发布公告](https://spring.io/blog/2026/11/20/spring-ai-2-1-0-GA-available-now/)

IDEA 断点：OpenAiChatAutoConfiguration.openAiChatModel、OpenAiChatModel.call、buildRequestPrompt、internalCall、stream、internalStream、streamChunks。启动时可加 --debug 查看条件评估报告（不要公开敏感配置）。

## 6. 测试与验证

```bash
./mvnw clean verify
./mvnw -pl spring-ai -Dtest=ChatModelServiceTest test
```

默认测试不启用 openai profile，不请求模型；测试覆盖同步、流式空块和完整响应。当前执行环境有 JDK 21，但无 Maven 且无法解析 GitHub 网络域名，未能下载依赖或执行编译、启动、单测。代码已按公开源码编写，仍需本地验证。真实 API 测试由用户配置密钥后手动执行。

下一节：ChatClient、Prompt 模板、结构化输出与高级客户端调用链。


## 7. 进阶源码：Generic Model API 与 Prompt / Response

已读取 Spring AI v2.1.0 标签下 Model、StreamingModel、StreamingChatModel、ModelRequest、ModelOptions、ModelResponse、ModelResult、Prompt、ChatResponse、Generation 源码。以下代码为省略注释的接口签名或教学片段。

### 7.1 泛型模型接口

```java
public interface Model<TReq extends ModelRequest<?>, TRes extends ModelResponse<?>> {
    TRes call(TReq request);
}
public interface StreamingModel<TReq extends ModelRequest<?>, TResChunk extends ModelResponse<?>> {
    Flux<TResChunk> stream(TReq request);
}
```

ChatModel 绑定 Prompt 和 ChatResponse，并继承 StreamingChatModel；后者继承 StreamingModel<Prompt, ChatResponse>。同步与流式能力分离，体现接口隔离。泛型约束保证请求、响应类型安全；Model 本身不负责 HTTP、重试或工具循环。

### 7.2 请求与响应契约

```java
public interface ModelRequest<T> {
    T getInstructions();
    @Nullable ModelOptions getOptions();
}
public interface ModelOptions {}
public interface ModelResponse<T extends ModelResult<?>> {
    @Nullable T getResult();
    List<T> getResults();
    ResponseMetadata getMetadata();
}
public interface ModelResult<T> {
    T getOutput();
    ResultMetadata getMetadata();
}
```

ModelOptions 是标记接口；ModelRequest 的泛型代表实际输入，不是请求对象自身。ModelResponse 的泛型代表单个结果对象，不是文本；ModelResult 的泛型才表示结果输出类型。

```mermaid
classDiagram
    ModelRequest <|.. Prompt
    ModelResponse <|.. ChatResponse
    ModelResult <|.. Generation
    Prompt --> Message : List
    Prompt --> ChatOptions : nullable
    ChatResponse --> Generation : List
    ChatResponse --> ChatResponseMetadata
    Generation --> AssistantMessage
    Generation --> ChatGenerationMetadata
```

### 7.3 Prompt 源码细节

Prompt implements ModelRequest<List<Message>>，包含消息列表和可空 ChatOptions。构造器检查列表及元素非 null，但直接保存传入列表，并不进行防御性复制；final 不代表整个对象深度不可变。getInstructions() 返回该列表。getContents() 将消息文本拼接，不保留角色边界，不能替代完整消息列表。

getSystemMessage() 查找第一个 SystemMessage；getUserMessage() 反向查找最后一个 UserMessage；找不到则返回对应空文本消息。getLastUserOrToolResponseMessage() 反向查找最近用户消息或工具响应。augmentSystemMessage(...) 替换首个系统消息，若不存在则在首位添加；返回新 Prompt。copy() 复制已支持的消息类型，保留 options 引用；不要假定任意自定义 Message 均可复制。

### 7.4 ChatResponse 与 Generation

ChatResponse implements ModelResponse<Generation>，包含 List<Generation> 和 ChatResponseMetadata。构造器用 List.copyOf 防御性复制列表；getResult() 返回首项或 null。getResults() 返回全部生成候选。Generation implements ModelResult<AssistantMessage>，getOutput() 返回模型消息，getMetadata() 返回该候选的 ChatGenerationMetadata。

响应级元数据描述整次响应（如 usage），结果级元数据描述单个生成候选（如 finish reason）。hasToolCalls() 检查所有候选，不能用文本是否为空来决定 Agent 是否结束。

### 7.5 流式文本与练习

StreamingChatModel 的 stream(String) 和 stream(Message...) 将输入包装为 Prompt，并通过 Optional 链提取每块文本，缺少结果或文本时返回空字符串。完整 Flux<ChatResponse> 保留元数据及工具信息；纯文本 Flux<String> 会丢失这些结构。不要把 chunk 等同于 token。

无外部模型练习：在 IDEA 或测试中构造 Prompt(List.of(new SystemMessage("Java 专家"), new UserMessage("JVM")))，观察 getInstructions()、getSystemMessage()、getUserMessage()、getOptions()；构造 new ChatResponse(List.of())，验证 getResult() 为 null、getResults() 为空、hasToolCalls() 为 false。注意本次仅文档整理，未执行测试。

源码入口：[Generic Model API](https://docs.spring.io/spring-ai/reference/api/generic-model.html)、[v2.1.0 model 包](https://github.com/spring-projects/spring-ai/tree/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model)、[Prompt](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/prompt/Prompt.java)、[ChatResponse](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/model/ChatResponse.java)、[Generation](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/model/Generation.java)。

下一小节：Message / MessagePart / ChatOptions，再进入 ChatClient。


## 8. 进阶源码：MessagePart、ToolCall 与 ChatOptions（Spring AI 2.1.0）

### 8.1 消息角色与内容

Message extends Content，仅额外声明 getMessageType()；getParts() 定义在 AbstractMessage，不在 Message 接口。MessageType 有 SYSTEM、USER、ASSISTANT、TOOL 四种角色。ToolCall 是 AssistantMessage 内容，不是第五种角色。

AbstractMessage 保存 messageType、metadata 和有序 List<MessagePart>。构造器 List.copyOf(parts)，metadata 则复制为 HashMap 并加入 messageType；getMetadata() 返回内部 Map，不能认为整个消息深度不可变。SYSTEM/USER 要求 parts 非空（不等于文本非空）。textContent 自 2.1.0 起废弃；getText() 是 TextPart 拼接后的兼容视图：parts 空时 null，非空但无 TextPart 时空字符串。SystemMessage 的公开 Builder 仍以 text/resource 为主；UserMessage 和 AssistantMessage 支持显式 part/parts。

```mermaid
classDiagram
    Content <|-- Message
    Message <|.. AbstractMessage
    AbstractMessage <|-- SystemMessage
    AbstractMessage <|-- UserMessage
    AbstractMessage <|-- AssistantMessage
    AbstractMessage <|-- ToolResponseMessage
    AbstractMessage --> MessagePart : ordered list
    MessagePart <|.. TextPart
    MessagePart <|.. ReasoningPart
    MessagePart <|.. ToolCallPart
    MessagePart <|.. ToolResultPart
    MessagePart <|.. MediaPart
    MessagePart <|.. UnknownPart
```

### 8.2 MessagePart 设计

位于 org.springframework.ai.chat.messages.part。sealed interface 明确 permits 上述六种 record 实现；定义 payload()、attributes()、withAttributes(...)。Jackson 使用 type 区分子类型，未知类型回退 UnknownPart。OpaquePayload(provider, kind, data) 保存厂商专有数据；ReasoningPart.replayableTo(provider) 在 payload 不为空时只允许匹配厂商。保留推理片段不意味着可获取隐藏推理，也不应默认向前端或日志暴露。

| Part | 主要内容 |
|---|---|
| TextPart | text |
| ReasoningPart | 可空 text / summary |
| ToolCallPart | AssistantMessage.ToolCall |
| ToolResultPart | id、name、List<MessagePart> content、isError |
| MediaPart | Media |
| UnknownPart | provider、kind、rawJson |

```markdown
| Part | 主要内容 |
|---|---|
| TextPart | text |
| ReasoningPart | 可空 text / summary |
| ToolCallPart | AssistantMessage.ToolCall |
| ToolResultPart | id、name、List<MessagePart> content、isError |
| MediaPart | Media |
| UnknownPart | provider、kind、rawJson |
```

ToolResultPart.toToolResponse() 只拼接其顶层 TextPart，丢失非文本内容、isError 和其他附加信息；旧 ToolResponse 投影不等于完整结构。ToolResponseMessage.getText() 不会递归读取 ToolResultPart.content。持久化、跨厂商转换与裁剪时应保留原始 parts，按实际适配器支持能力回放。

### 8.3 ToolCall 与流式完成状态

AssistantMessage.ToolCall 是 record(String id, String type, String name, String arguments)。arguments 是字符串，通常是 JSON 参数，而非已校验的 Java 对象。ToolCallPart 包装 ToolCall；ToolResponseMessage.ToolResponse 是 record(String id, String name, String responseData)，可通过 ToolResultPart.of 转换。

StreamingParts.partial(part,index) 添加 partIndex 和 partial=true 属性；complete(part,index) 移除 partial 标记并保留索引；strip 清除两种流式属性。AssistantMessage.getToolCalls() 和 hasToolCalls() 仅筛选未标记 partial 的 ToolCallPart。完成标记并不负责拼接 JSON、校验参数或授权执行，不能直接把 partial 转成 complete 就执行。

```java
var call = new AssistantMessage.ToolCall(
        "call_01", "function", "getJvmMetrics", "{\"service\":\"order-service\"}");
var assistant = AssistantMessage.builder()
        .part(ToolCallPart.of(call))
        .build();
var tool = ToolResponseMessage.builder()
        .result(new ToolResultPart(call.id(), call.name(),
                List.of(TextPart.of("{\"cpu\":0.82}")), false, null, Map.of()))
        .build();
```

示例中的指标为模拟数据。工具调用请求不是执行成功证明；应用负责白名单、参数校验、权限和结果校验。

### 8.4 Agent 上下文的真实演进

```mermaid
sequenceDiagram
    participant A as Agent Runtime
    participant M as ChatModel
    participant T as ToolCallingManager
    A->>M: Prompt [System, User]
    M-->>A: AssistantMessage [ToolCallPart]
    A->>T: executeToolCalls(prompt, response)
    T-->>A: ToolExecutionResult (conversationHistory)
    A->>M: Prompt [System, User, Assistant, Tool]
    M-->>A: AssistantMessage (answer or next tool call)
```

DefaultToolCallingManager.doExecuteToolCalls 选取首个包含完整工具调用的 Generation，读取 prompt options 中的 tool context，执行工具批次，并构建历史。buildConversationHistoryAfterToolExecution 新建 ArrayList，依次追加 assistantMessage 与 toolResponseMessage；恢复场景若尾部已有相同工具调用的 AssistantMessage，会先去掉该尾项以避免重复。执行前检查人工确认；默认解析回退关闭，默认单工具 40 次、总计 150 次限制（可配置，不等于整个 Agent 的预算）。ToolExecutionResult 还包含 returnDirect，运行时不能无条件再次调用模型。业务层仍需校验身份、授权、循环上限、超时和 Token 预算。

工具响应应与原请求 id 对应；不能仅保存用户和助手文本、丢失工具请求或结果。ToolResultPart 支持富内容，但已查阅的 DefaultToolCallingManager 当前仍使用旧 ToolResponse 列表构造部分执行结果，不要假设它自动保留所有富内容。

### 8.5 ChatOptions 与工具上下文

ChatOptions extends ModelOptions，定义 model、frequencyPenalty、maxTokens、presencePenalty、stopSequences、temperature、topK、topP 的可空 getter，以及 builder()/mutate()。DefaultChatOptions 用 final 字段，stopSequences 防御性复制。DefaultChatOptionsBuilder.combineWith 对兼容 Builder 的非空标量采用后者覆盖；stopSequences 是拼接而非覆盖。null 在该合并方法中通常表示不覆盖，而不是清除。

ToolCallingChatOptions extends ChatOptions，新增 getToolCallbacks() 与 getToolContext()。DefaultToolCallingChatOptions.Builder.combineWith 拼接 callbacks、合并 context（同 key 后者覆盖）；静态 mergeToolCallbacks 则在运行时列表非空时直接选运行时列表，否则用默认列表；两个合并入口的语义不同。validateToolCallbacks 可检查重名。

OpenAiChatOptions implements ToolCallingChatOptions, StructuredOutputChatOptions，并非继承 DefaultChatOptions；还包含 reasoningEffort、toolChoice、parallelToolCalls、maxCompletionTokens 等厂商参数。源码默认 model 是 GPT_5_MINI 对应字符串，但本仓库 profile 显式配置模型，不能混淆。直接 ChatModel 请求应沿用已配置的厂商 options，例如 chatModel.getOptions().mutate().temperature(0.2).build()；模型必须支持该参数。不要把 ToolContext 当成要发给 LLM 的提示词，工具使用的租户/权限信息必须由服务端可信身份生成，不能信任模型 arguments 中的租户标识。

### 8.6 无模型调用测试

本节新增 MessageStructureTest，覆盖 parts 顺序、文本投影、partial 工具调用过滤、工具结果 id、options 合并。执行：

```bash
./mvnw -pl spring-ai -Dtest=MessageStructureTest test
```

新增测试未实际执行，需本地验证。无 POM、模型配置或业务接口改动。

### 8.7 对应版本源码

- [AbstractMessage](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/messages/AbstractMessage.java)
- [AssistantMessage](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/messages/AssistantMessage.java)
- [ToolResponseMessage](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/messages/ToolResponseMessage.java)
- [MessagePart 包](https://github.com/spring-projects/spring-ai/tree/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/messages/part)
- [ChatOptions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/prompt/ChatOptions.java)
- [DefaultChatOptionsBuilder](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/prompt/DefaultChatOptionsBuilder.java)
- [ToolCallingChatOptions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallingChatOptions.java)
- [DefaultToolCallingManager](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/DefaultToolCallingManager.java)
- [OpenAiChatOptions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/models/spring-ai-openai/src/main/java/org/springframework/ai/openai/OpenAiChatOptions.java)

下一章：ChatClient 与 PromptTemplate。
