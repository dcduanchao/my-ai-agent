# 02 Spring AI 整体架构与核心原理

> 学习基线：JDK 21、Spring Boot 4.2.0、Spring AI BOM 2.1.0（以项目 POM 为准）。
> 本节为架构理论笔记，不引入模型依赖，不执行真实模型请求。具体版本的源码类及行为将在后续实战中逐项验证。

## 1. 学习目标

- 理解 Spring AI 的定位、模型抽象与厂商实现的关系。
- 区分 ChatModel、ChatClient、Advisor 的职责。
- 理解普通模型调用如何演进为 Agent Loop。
- 建立后续自动装配及源码分析的阅读主线。

## 2. Spring AI 的定位

Spring AI 是 Java AI 应用开发框架，不负责模型训练或 GPU 推理。它将模型调用、工具、向量检索、会话与观测等能力抽象成可组合的 Java 接口。

| 组件 | 主要职责 |
|---|---|
| ChatModel | 聊天模型统一抽象 |
| ChatClient | 高级 Fluent API 与应用开发入口 |
| Advisor | 请求、响应及执行链增强 |
| ToolCallback | 工具定义与执行适配 |
| EmbeddingModel | 文本向量化 |
| VectorStore | 向量存储与检索 |
| MCP | 标准化连接外部工具、资源和提示词 |

上表 Markdown 源码（可复制）：

```markdown
| 组件 | 主要职责 |
|---|---|
| ChatModel | 聊天模型统一抽象 |
| ChatClient | 高级 Fluent API 与应用开发入口 |
| Advisor | 请求、响应及执行链增强 |
| ToolCallback | 工具定义与执行适配 |
| EmbeddingModel | 文本向量化 |
| VectorStore | 向量存储与检索 |
| MCP | 标准化连接外部工具、资源和提示词 |
```

## 3. 整体架构

以下是学习用的逻辑分层，并非官方规定的固定六层，也不是完整源码调用栈。

```mermaid
flowchart TD
    App["应用层：Controller / Service / Agent / Workflow"]
    Client["客户端层：ChatClient"]
    Advisor["增强层：Advisor Chain"]
    Model["模型抽象层：ChatModel"]
    Provider["厂商实现层：OpenAI / Ollama 等"]
    LLM["模型服务：HTTP / SDK / LLM API"]
    App --> Client --> Advisor --> Model --> Provider --> LLM
    Advisor -.-> Tools["Tool Calling / MCP"]
    Advisor -.-> Context["Memory / RAG / Context"]
    App -.-> Model
```

横向能力包括 Spring Boot 自动装配、配置管理、Micrometer 可观测性与评估。不同模型的高级能力并不完全一致，必要时使用厂商专属选项。

## 4. ChatModel 与 ChatClient

ChatModel 是底层模型接口，适合理解 Prompt、消息、模型参数及 ChatResponse，或者自己控制工具执行流程。

```java
import org.springframework.ai.chat.model.ChatModel;

// chatModel 为已注入的 ChatModel 实例
String answer = chatModel.call("什么是 Java Agent？");
```

ChatClient 基于 ChatModel 提供高级 API，允许组合 Advisor、会话、RAG 与工具调用能力。

```java
import org.springframework.ai.chat.client.ChatClient;

// chatClient 为已构建的 ChatClient 实例
String answer = chatClient.prompt()
        .system("你是一名 Java 技术专家")
        .user("什么是 Java Agent？")
        .call()
        .content();
```

以上为调用片段，不是独立可编译的 Java 文件。

| 对比 | ChatModel | ChatClient |
|---|---|---|
| 定位 | 模型层 | 应用客户端层 |
| 同步及流式 | 支持 | 支持 |
| Advisor Chain | 不直接提供 | 支持 |
| Memory / RAG | 自行组合 | 可通过 Advisor 组合 |
| Agent Loop | 可自行实现 | 可通过工具调用 Advisor 管理 |

```markdown
| 对比 | ChatModel | ChatClient |
|---|---|---|
| 定位 | 模型层 | 应用客户端层 |
| 同步及流式 | 支持 | 支持 |
| Advisor Chain | 不直接提供 | 支持 |
| Memory / RAG | 自行组合 | 可通过 Advisor 组合 |
| Agent Loop | 可自行实现 | 可通过工具调用 Advisor 管理 |
```

Spring AI 2.x 学习重点之一是工具执行循环由模型层向 Advisor 层迁移。不要假设所有版本、厂商与配置都具有相同默认行为；后续以实际依赖及源码验证 ToolCallingAdvisor 的注册条件和循环逻辑。

## 5. 普通请求时序

```mermaid
sequenceDiagram
    participant App as Application
    participant Client as ChatClient
    participant Advisor as Advisor Chain
    participant Model as ChatModel
    participant LLM as LLM API
    App->>Client: prompt().call()
    Client->>Advisor: ChatClientRequest
    Advisor->>Model: Prompt
    Model->>LLM: Model request
    LLM-->>Model: Model response
    Model-->>Advisor: ChatResponse
    Advisor-->>Client: ChatClientResponse
    Client-->>App: content()
```

请求增强可以包括提示词、历史消息、知识库检索等；响应增强可以包括校验、记录与监控。是否执行这些功能取决于实际注册的 Advisor。

## 6. 从普通对话到 Agent

普通对话主要由模型生成回答；工具型 Agent 还需要执行工具并根据观察结果继续推理。

```mermaid
flowchart TD
    Start["用户任务"] --> Think["模型推理"]
    Think --> Decide{"是否请求工具？"}
    Decide -->|否| End["返回结果"]
    Decide -->|是| Check["权限、参数与预算检查"]
    Check --> Exec["执行 Java / MCP 工具"]
    Exec --> Obs["工具结果加入上下文"]
    Obs --> Think
    Check -->|拒绝或超限| Stop["安全终止或反馈"]
```

示例：JVM 智能运维 Agent 根据用户问题调用 getJvmMetrics，获取 CPU、堆内存与 GC 指标，再由模型生成诊断结论。这里是概念案例，尚未开发真实工具。

Agent 可以概念化为 Model + Harness：Harness 包括执行循环、工具管理、上下文、记忆、状态、权限、预算、终止条件与观测。Agent Loop 并不等于完整的多 Agent 图编排。

## 7. 源码阅读主线

后续以项目实际解析到的 JAR 和对应版本源码为依据，优先查找：

- ChatModel、StreamingChatModel：模型接口。
- Prompt、Message、ChatOptions、ChatResponse：请求响应模型。
- ChatClient、DefaultChatClient：高级客户端及构建过程。
- CallAdvisor、StreamAdvisor、Advisor Chain：责任链。
- ToolCallingAdvisor、ToolCallingManager、ToolCallback：工具执行循环。
- OpenAI 等厂商实现和自动装配：具体类名、模块与条件需在下一节确认。

IDEA 中优先使用 Go to Declaration、Find Usages 和 Debug 调用栈。源码阅读顺序从入口到模型，再返回到 Advisor 与工具循环，不需要一开始遍历整个框架源码。

设计思想：模型实现体现策略与适配器思想，Fluent API 使用 Builder，Advisor 使用责任链思想，自动装配依赖 IoC 与条件配置。

## 8. 自测与总结

1. Spring AI 是否负责训练模型？—— 不负责。
2. 底层聊天模型接口是什么？—— ChatModel。
3. ChatClient 相较 ChatModel 增加了什么？—— 高级调用入口及 Advisor 组合机制。
4. Advisor 的主要设计思想是什么？—— 责任链。
5. Agent 为什么需要循环？—— 模型可能多次请求工具，并根据执行结果调整后续行动。

记忆主线：ChatClient → Advisor → ChatModel → Provider → LLM API。

## 9. 下一节

Spring AI 自动装配与 ChatModel 实战：选择模型 Starter、检查 Maven 依赖树、分析 Bean 创建条件、配置环境变量、实现同步与流式调用及测试。未确认模型服务与实际依赖前，不预先加入具体厂商配置。

## 10. 参考入口

- [Spring AI 官方文档](https://docs.spring.io/spring-ai/reference/)
- [Spring AI GitHub 源码](https://github.com/spring-projects/spring-ai)
- [Advisor 文档](https://docs.spring.io/spring-ai/reference/api/advisors.html)
- [Tool Calling 文档](https://docs.spring.io/spring-ai/reference/api/tools.html)

文档链接为后续查证入口，本次仅整理已有课程内容，未重新验证版本源码、编译或运行。
