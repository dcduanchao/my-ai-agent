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
