# 第九章 MCP / Agent Skills

状态：示例及离线测试已编写，编译、协议联调及真实模型测试待执行。

## 9.1 目标与边界

JDK 21 / Boot 4.2.0 / AI 2.1.0 不变。MCP 是跨进程能力协议，Tool Calling 是模型与宿主的工具执行机制；Skill 是可复用的任务知识与操作指令。三者可以组合，不是互相替代。

| 能力 | 职责 |
|---|---|
| Tool | 执行具体操作 |
| MCP | 发现、调用外部能力 |
| Skill | 描述何时及如何完成任务 |

```markdown
| 能力 | 职责 |
|---|---|
| Tool | 执行具体操作 |
| MCP | 发现、调用外部能力 |
| Skill | 描述何时及如何完成任务 |
```

## 9.2 MCP 架构与协议

Host 管理模型、权限、多个 Client；每个 Client 与 Server 建立协议连接。Server 可提供 tools、resources、prompts；客户端能力还包括 roots、sampling、elicitation，须按协议版本及能力协商处理。工具不是 LLM 自行联网调用，实际执行由宿主完成。

```mermaid
flowchart LR
    U[User] --> H[Host / ChatClient]
    H --> L[LLM]
    H --> T[ToolCallingManager]
    T --> A[SyncMcpToolCallback]
    A --> C[McpSyncClient]
    C -->|JSON-RPC| S[MCP Server]
    S --> F[Calculator]
```

本章选用 legacy Streamable HTTP，学习 initialize、notifications/initialized、tools/list、tools/call。JSON-RPC 请求有 id，响应对应 id，通知没有 id。以下为示意，真实协议版本由 SDK 协商。

```json
{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"multiply","arguments":{"a":6,"b":7}}}
```

Spring AI 2.1.0 还支持 2026-07-28 modern 协议：无状态、没有 initialize 握手，连接 protocol=MODERN，使用不同 SDK 包。不要把 legacy 生命周期套用到 modern。

## 9.3 Transport

| 类型 | 特点 |
|---|---|
| STDIO | 本地子进程 stdin/stdout；日志走 stderr |
| HTTP/SSE | 旧式 SSE 接收与独立 POST 发送 |
| Streamable HTTP | HTTP POST/GET，可使用 SSE 返回流 |
| Modern HTTP | 2026-07-28 revision，无状态 |

```markdown
| 类型 | 特点 |
|---|---|
| STDIO | 本地子进程 stdin/stdout；日志走 stderr |
| HTTP/SSE | 旧式 SSE 接收与独立 POST 发送 |
| Streamable HTTP | HTTP POST/GET，可使用 SSE 返回流 |
| Modern HTTP | 2026-07-28 revision，无状态 |
```

## 9.4 Server 与 Client 实战

第九章服务端已拆到独立 Maven 模块 [mcp-server](../../mcp-server/README.md)，仅引入 spring-ai-starter-mcp-server-webmvc；spring-ai 模块仅保留 spring-ai-starter-mcp-client 和 Skills。两个模块独立管理 BOM，无 Java/Maven 代码依赖，通过 MCP 协议通信。Client 默认关闭，Server 模块默认启用。

终端 1：启动独立 Server，入口 com.dc.mcp.server.McpServerApplication，工具 com.dc.mcp.server.McpCalculator。无需 profile、模型密钥、Ollama 或 Qdrant。

```bash
./mvnw -pl mcp-server spring-boot:run
```

配置位于 mcp-server/src/main/resources/application.properties。端口 9091，绑定 loopback，MCP 路径 /mcp。McpCalculator 使用 @McpTool 与 @McpToolParam 自动生成 schema；关闭 ToolCallback converter，避免意外发布其他章节的工具。readOnlyHint 仅为提示而非权限控制。

终端 2：使用原有 OpenAI 配置及 mcp-client profile。

```bash
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai,mcp-client
curl -H 'Content-Type: text/plain' -d '请使用乘法工具计算 6 乘 7' http://localhost:9090/api/mcp/chat
```

Client 连接 9091，超时 10 秒。McpClientConfig 使用 McpToolFilter 只接受原名 multiply；McpChatService 将 provider.getToolCallbacks() 交给 ChatClient，ToolCallingAdvisor + ToolCallingManager 限制单工具 3 次、总调用 6 次。模型仍可能不选择工具；真实结果未验证。学习接口不应直接暴露公网。

## 9.5 源码链路与设计模式

```mermaid
sequenceDiagram
    participant C as ChatClient
    participant P as SyncMcpToolCallbackProvider
    participant M as ChatModel
    participant A as SyncMcpToolCallback
    participant S as MCP Server
    C->>P: getToolCallbacks
    P->>S: tools/list（缓存未命中）
    P-->>C: ToolCallback[]
    C->>M: Prompt + ToolDefinition
    M-->>C: ToolCall
    C->>A: call(JSON arguments)
    A->>S: tools/call(original name)
    S-->>A: CallToolResult
    A-->>C: JSON content
    C->>M: ToolResponseMessage
    M-->>C: final answer
```

- McpToolCallbackAutoConfiguration：按 SYNC/ASYNC 创建 provider，支持 legacy 和 modern 连接。
- SyncMcpToolCallbackProvider.getToolCallbacks：legacy client.listTools → filter → prefix → adapter → 重名检查 → cache。McpToolsChangedEvent 使缓存失效；modern callbacks 每次解析，不复用该缓存。
- SyncMcpToolCallback.getToolDefinition：把远程 tool 描述和 schema 转成统一定义。Adapter 模式，屏蔽协议细节。
- SyncMcpToolCallback.call：JSON 转 Map，调用原始远程工具名而非模型可见前缀名，ToolContext 经 converter 转 metadata，返回 content 的 JSON。McpError 协议错误直接传播；其他异常与 isError 结果转换为 ToolExecutionException。
- McpToolFilter / McpToolNamePrefixGenerator：策略模式。Provider 负责发现与工厂式创建。工具循环仍由第六章组件负责。
- 传统 MCP client Bean 是应用级单例，session 不是租户边界；多租户应按身份隔离会话及权限。

## 9.6 Agent Skills

Skill 是目录化的任务指令、资源和可选脚本。常见规范使用 SKILL.md YAML front matter（name、description）及 Markdown 正文。渐进式加载：先提供少量元信息，选择后加载完整指令，必要时读取引用资源。与 RAG 检索知识、MCP 调用能力互补。

```mermaid
flowchart TD
    A[用户任务] --> B[Skill metadata]
    B --> C[选择 Skill]
    C --> D[加载 SKILL.md]
    D --> E[ChatClient system instructions]
    E --> F[按权限选择 Tool / MCP]
```

本章 SkillCatalog 是教学自定义实现，不声称是 Spring AI 通用原生 Skills API；官方 v2.1.0 源码有 Anthropic 专用 Skill 类型，不等于跨模型本地 Skills loader。SkillCatalog.list() 提供白名单元信息，load(name) 仅读取已知 classpath 文件；SkillChatService 在 skills,openai profile 下显式选择并注入可信系统指令，不自动执行脚本，不实现模型自主选择。生产中还需签名、来源校验、资源边界、上下文预算和权限审批。

路径：src/main/resources/skills/jvm-review/SKILL.md。示例 JVM 诊断只读，不采集真实生产数据。下一章再将技能选择纳入 Agent Runtime。

## 9.7 测试

```bash
./mvnw -pl mcp-server -Dtest=McpCalculatorTest test
./mvnw -pl spring-ai -Dtest=McpChapterTest,SkillCatalogTest test
./mvnw -pl mcp-server,spring-ai -am verify
```

离线测试：服务端 McpCalculatorTest 验证整数乘法及溢出，客户端 McpChapterTest 验证真实 Spring AI adapter + mock SDK client 验证原名及参数、Skill 白名单加载与路径拒绝。无收费模型、无网络请求。当前环境无 Maven，GitHub DNS 不通，未运行测试；真实 HTTP 初始化/发现/调用与 LLM 选工具也待本地验证。不要将这些标记为通过。

## 9.8 安全

绑定 loopback；生产 HTTP 需 TLS、身份认证、每次授权、租户隔离、输入 schema 校验和审计。MCP 工具描述、返回内容均不可信，防 prompt injection；拒绝未授权工具及任意 URL、路径。工具提示不替代强制授权。副作用需要确认及幂等，不盲目重试。限制调用次数、请求超时和总预算；本章只实现调用次数与客户端超时，未实现端到端预算。

## 9.9 对应版本源码

- [MCP Client 官方文档](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/mcp/mcp-client-boot-starter-docs.adoc)
- [Streamable HTTP Server](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/mcp/mcp-streamable-http-server-boot-starter-docs.adoc)
- [MCP annotations](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-docs/src/main/antora/modules/ROOT/pages/api/mcp/mcp-annotations-server.adoc)
- [SyncMcpToolCallbackProvider](https://github.com/spring-projects/spring-ai/blob/v2.1.0/mcp/common/src/main/java/org/springframework/ai/mcp/SyncMcpToolCallbackProvider.java)
- [SyncMcpToolCallback](https://github.com/spring-projects/spring-ai/blob/v2.1.0/mcp/common/src/main/java/org/springframework/ai/mcp/SyncMcpToolCallback.java)
- [Agent Skills specification](https://agentskills.io/specification)

下一章：Agent Runtime / ReAct / Loop。先完成本章本地验证。
