# 04 ChatClient 核心架构与高级 API

基线：JDK 21 / Spring Boot 4.2.0 / Spring AI 2.1.0。源码依据为官方 v2.1.0 标签。当前 OpenAI Starter 已传递引入 spring-ai-client-chat 和 spring-ai-autoconfigure-model-chat-client，无需修改 POM。

## 4.1 架构

```mermaid
flowchart TD
    B[ChatClient.Builder] --> C[DefaultChatClient]
    C --> S[DefaultChatClientRequestSpec]
    S --> U[DefaultChatClientUtils]
    U --> R[ChatClientRequest: Prompt + Context]
    S --> A[DefaultAroundAdvisorChain]
    R --> A
    A --> T[ChatModelCallAdvisor / ChatModelStreamAdvisor]
    T --> M[ChatModel]
```

ChatModel 是模型调用抽象，ChatClient 是组织请求、参数合并、Advisor、输出转换的高级客户端。Builder 参与初始化，不是每次请求的执行层。

## 4.2 自动装配

模块 spring-ai-autoconfigure-model-chat-client 中 ChatClientAutoConfiguration 在 ToolCallingAutoConfiguration 之后执行，要求 ChatClient 在类路径上，并检查 spring.ai.chat.client.enabled（默认 true）。注册 prototype 作用域的 ChatClient.Builder，@ConditionalOnMissingBean 允许应用覆盖。方法依赖 ChatModel；不是自动提供 ChatClient 单例。多模型场景需明确选择模型（例如自行构建各客户端），避免歧义。无模型时不应主动获取该 Builder；项目已有 openai profile，新增 Service/Controller 同样受其控制。

Builder 使用 ObservationRegistry（无唯一值时 NOOP）、观察约定及可用的 ToolCallingAdvisor.Builder，经 ChatClientBuilderConfigurer 应用有序 customizer。旧 ChatClientCustomizer 已废弃，优先 ChatClientBuilderCustomizer。

配置：
- spring.ai.chat.client.enabled：默认 true。
- spring.ai.chat.client.tool-calling.enabled：默认 true；关闭自动注册，不代表模型不能返回工具请求。
- spring.ai.chat.client.tool-calling.advisor-order：控制工具 Advisor 顺序。
- spring.ai.chat.client.observations.log-prompt / log-completion：默认 false；不要随意打开敏感日志。

## 4.3 Builder 与 Fluent API

ChatClient.create(model) 委托 builder(model).build()；静态 builder 默认 ObservationRegistry.NOOP，不等同于容器注入的 Builder（后者有自动装配的扩展及观察配置）。

DefaultChatClientBuilder 持有可变 defaultRequest（DefaultChatClientRequestSpec）；defaultSystem/defaultOptions/defaultTools 等方法委托它；build() 创建 DefaultChatClient(defaultRequest)，没有在这里复制 defaultRequest。因此 Builder 构建后不应继续修改或跨线程共享；需要派生客户端使用 client.mutate() 或 builder.clone()。
```java
ChatClient jvmClient = client.mutate()
        .defaultSystem("你是一名 JVM 调优专家")
        .build();

ChatClient databaseClient = client.mutate()
        .defaultSystem("你是一名数据库专家")
        .build();
```
DefaultChatClient.prompt() 通过复制构造器生成新 RequestSpec，复制集合容器并 clone options customizer（不代表所有对象深度复制）。每个请求独立创建，不缓存可变 RequestSpec。prompt(String) 委托 prompt(new Prompt(content))，prompt(Prompt) 追加消息并合并已有 options customizer。

```java
ChatClient client = builder.defaultSystem("Java 专家").build();
String answer = client.prompt()
        .user(u -> u.text("解释 {topic}").param("topic", "JVM"))
        .call().content();
```

DefaultPromptUserSpec / DefaultPromptSystemSpec 收集 text、params、metadata；user spec 还支持 media。Consumer 执行后将这些配置合并到 RequestSpec。直接 user(String) 保存文本；只有 params 非空时 DefaultChatClientUtils 才执行模板渲染。固定模板 + 参数适合用户输入；不要将用户输入视作可信系统指令。

## 4.4 请求转换与 Options

DefaultChatClientUtils.toChatClientRequest：
1. 非空白 system 文本（有参数时渲染）。
2. messages(...) 显式历史消息。
3. 非空白 user 文本（有参数时渲染，携带媒体）。
4. 从 chatModel.getOptions().mutate() 开始，combineWith 请求 options customizer。
5. 若 builder 支持 ToolCallingChatOptions.Builder，则组装工具、检查重名、注入 ToolContext。
6. 构造 Prompt；advisor params 放入 ChatClientRequest.context，而不是模型消息。

注意 Spring AI 2.1 的 options(...) 和 defaultOptions(...) 接收 ChatOptions.Builder，不是 build() 后的对象。RequestSpec.options(...) 直接替换当前 customizer；因此单次 options 可替换客户端默认 customizer，而模型默认参数仍由 Utils 合并。combineWith 具体规则由 Builder 实现决定，不能假设所有厂商参数均兼容。

```java
client.prompt().user("介绍 JVM")
        .options(ChatOptions.builder().temperature(0.2))
        .call().content();
```

ChatClientRequest(Prompt, Map context) 与 ChatClientResponse(ChatResponse, Map context) 是 record，context 供 Advisor 间传递信息，不保证深度不可变，不应放入未授权敏感信息。

## 4.5 执行时序

```mermaid
sequenceDiagram
    participant S as RequestSpec
    participant R as CallResponseSpec
    participant A as AdvisorChain
    participant T as ChatModelCallAdvisor
    participant M as ChatModel
    S->>S: call() / buildAdvisorChain()
    S-->>R: request + chain
    R->>A: content() / nextCall(request)
    A->>T: adviseCall(request,chain)
    T->>M: call(prompt)
    M-->>T: ChatResponse
    T-->>R: ChatClientResponse
```

call() 只是准备执行，真正请求发生在 content()/chatResponse()/chatClientResponse()/entity() 等终端方法。不要对同一个 CallResponseSpec 重复提取多个结果；应一次取完整响应再解析，避免重复执行或链状态问题。stream() 构建 StreamResponseSpec，订阅 Flux 后通过 deferContextual 执行 nextStream。

buildAdvisorChain() 自动注册 ToolCallingAdvisor（即便初始无工具，以支持后续动态注入），但关闭开关或已有 ToolAdvisor 时不重复注册；超过一个 ToolAdvisor 会报错。下游存在 MemoryAdvisor 时自动工具 Advisor 的 conversationHistoryEnabled 被关闭。链尾加入 ChatModelCallAdvisor 与 ChatModelStreamAdvisor，两者 order 为 LOWEST_PRECEDENCE。同步终端调用 chatModel.call；流式终端调用 chatModel.stream 并 map 包装，随后 publishOn boundedElastic。下一章深入责任链排序及工具循环。

## 4.6 输出 API

| API | 输出 |
|---|---|
| call().content() | 可空文本 |
| call().chatResponse() | 可空模型响应 |
| call().chatClientResponse() | 模型响应 + Advisor context |
| call().entity(Class) | 结构化 Java 对象 |
| stream().content() | Flux<String> |
| stream().chatResponse() | Flux<ChatResponse> |
| stream().chatClientResponse() | Flux<ChatClientResponse> |

```markdown
| API | 输出 |
|---|---|
| call().content() | 可空文本 |
| call().chatResponse() | 可空模型响应 |
| call().chatClientResponse() | 模型响应 + Advisor context |
| call().entity(Class) | 结构化 Java 对象 |
| stream().content() | Flux<String> |
| stream().chatResponse() | Flux<ChatResponse> |
| stream().chatClientResponse() | Flux<ChatClientResponse> |
```

entity(Class) 使用 StructuredOutputConverter/BeanOutputConverter 生成格式指令并解析响应；ChatModelCallAdvisor 在默认模式下增强最后用户消息。entity(Type.class, spec -> spec.useProviderStructuredOutput()) 在 options 支持 StructuredOutputChatOptions 时将 schema 写入模型参数；还可用 validateSchema() 添加 StructuredOutputValidationAdvisor。模型支持范围、转换失败及校验额外调用需要单独处理。流式 content() 通过 Optional 提取文本并用 hasLength 过滤，保留空格但丢弃无文本的块。

## 4.7 实战

- [ChatClientService](../../spring-ai/src/main/java/com/dc/chatclient/service/ChatClientService.java)
- [ChatClientController](../../spring-ai/src/main/java/com/dc/chatclient/controller/ChatClientController.java)
- [ChatClientTest](../../spring-ai/src/test/java/com/dc/chatclient/ChatClientTest.java)

保留原模型配置、业务代码和 POM。新接口仅在 openai profile 启用，全部使用 POST JSON，stream 返回 SSE。结构化输出示例使用 TopicSummary record；默认转换不能保证语义正确。response 仅供本地学习观察，生产建议采用专用 DTO。

```bash
export OPENAI_API_KEY='实际密钥'
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai
curl -X POST http://localhost:9090/api/chat-client/chat -H 'Content-Type: application/json' -d '{"message":"介绍 JVM"}'
curl -X POST http://localhost:9090/api/chat-client/template -H 'Content-Type: application/json' -d '{"message":"虚拟线程"}'
curl -X POST http://localhost:9090/api/chat-client/structured -H 'Content-Type: application/json' -d '{"message":"JVM"}'
curl -X POST http://localhost:9090/api/chat-client/response -H 'Content-Type: application/json' -d '{"message":"介绍 JVM"}'
curl -N -X POST http://localhost:9090/api/chat-client/stream -H 'Content-Type: application/json' -d '{"message":"介绍 JVM"}'
```

## 4.8 单元测试与 Debug

使用 Mockito 模拟 ChatModel，但使用真实 ChatClient、默认 Builder、请求转换及 Advisor Chain。测试 5 项：终端方法前不调用模型、模板及默认系统消息、请求参数与默认值隔离、JSON 转 record、流式保留空格。无需 API Key、不消耗 Token。

```bash
./mvnw -pl spring-ai -Dtest=ChatClientTest test
./mvnw -pl spring-ai -am clean verify
```

断点顺序：ChatClientAutoConfiguration.chatClientBuilder → DefaultChatClientBuilder.build → DefaultChatClient.prompt → DefaultChatClientRequestSpec.call → DefaultChatClientUtils.toChatClientRequest → DefaultCallResponseSpec.content → doGetObservableChatClientResponse → ChatModelCallAdvisor.adviseCall → OpenAiChatModel.call。流式从 DefaultStreamResponseSpec.doGetObservableFluxChatResponse 进入。源码核对已完成；本次 Maven 测试尚未执行，不能标记通过。

## 4.9 官方源码

- [ChatClient](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/ChatClient.java)
- [DefaultChatClient](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/DefaultChatClient.java)
- [DefaultChatClientBuilder](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/DefaultChatClientBuilder.java)
- [DefaultChatClientUtils](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/DefaultChatClientUtils.java)
- [ChatClientAutoConfiguration](https://github.com/spring-projects/spring-ai/blob/v2.1.0/auto-configurations/models/chat/client/spring-ai-autoconfigure-model-chat-client/src/main/java/org/springframework/ai/model/chat/client/autoconfigure/ChatClientAutoConfiguration.java)
- [ChatModelCallAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ChatModelCallAdvisor.java)
- [ChatModelStreamAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ChatModelStreamAdvisor.java)

下一章：[Advisor 责任链](05-advisor.md)。
