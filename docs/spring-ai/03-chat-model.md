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
