# Spring AI

当前学习模块，保留 JDK 21、Spring Boot 4.2.0、Spring AI 2.1.0。

- [对应学习文档](../docs/spring-ai/README.md)
- [总学习路线](../docs/roadmap.md)

从仓库根目录执行 `./mvnw -pl spring-ai -am verify`。

## 本地模型密钥

在本模块的 `pom.xml` 旁创建 `application-local.properties`，按下面的格式填写。Git 会忽略此文件，它也在 Maven 资源目录之外。

```properties
OPENAI_API_KEY=你的密钥
```

使用 DashScope 时可在同一文件中填写 `DASHSCOPE_API_KEY`。从仓库根目录或 `spring-ai` 模块目录启动时，应用会自动读取本地配置。同名环境变量优先。共享的模型名称和服务地址继续在 `src/main/resources/application-openai.properties` 中维护。

在 PowerShell 中从仓库根目录启动真实模型示例：

```powershell
.\mvnw.cmd -pl spring-ai spring-boot:run
```

第五章：[Advisor 责任链](../docs/spring-ai/05-advisor.md)，代码位于 `com.dc.advisor`；离线测试 `./mvnw -pl spring-ai -Dtest=AdvisorTest test`（第五章已有通过记录）。

第六章：[Tool Calling](../docs/spring-ai/06-tool-calling.md)，代码 `com.dc.tool`，离线测试 `./mvnw -pl spring-ai -Dtest=ToolCallingTest test`（待执行）。

第七章：[Memory / Session](../docs/spring-ai/07-memory-context.md)，代码 `com.dc.memory`，离线测试 `./mvnw -pl spring-ai -Dtest=SessionMemoryTest,LegacyMemoryTest test`（待执行）。新增 BOM 管理的 session advisor 依赖，版本不变。

第八章：[Embedding / Vector Store / RAG](../docs/spring-ai/08-embedding-vector-store-rag.md)，代码 `com.dc.rag`，离线测试 `./mvnw -pl spring-ai -Dtest=RagTest test`（待执行）。新增 BOM 管理的 RAG 依赖，版本不变。

第八章补充：Ollama + Qwen3-Embedding，先 `ollama pull qwen3-embedding:0.6b`，再使用 `openai,ollama-embedding` profiles；真实测试需 `RUN_OLLAMA_EMBEDDING_TEST=true`，尚未执行。详见第八章 8.11。

RAG REST：`/api/rag/ingest`、`/search`、`/basic`、`/modular`（均为 POST，路径前缀 `/api/rag`）。见第八章 8.12，MVC 测试待执行。
启动时默认加载 `openai` 和 `ollama-embedding` 两个 profile。OpenAI 负责聊天，Ollama 负责向量化。使用第八章的 0.6b 模型示例时，将 `OLLAMA_EMBEDDING_MODEL` 设为已下载的 `qwen3-embedding:0.6b`。真实模型测试通过 `RUN_OLLAMA_EMBEDDING_TEST=true` 单独启用。详见第八章 8.11。

第九章：[MCP / Agent Skills](../docs/spring-ai/09-mcp-skills.md)，代码 com.dc.mcp、com.dc.skills。MCP Server 已迁至独立 [mcp-server](../mcp-server/README.md) 模块，先执行 `./mvnw -pl mcp-server spring-boot:run`；本模块仅保留 Client，默认关闭，使用 openai,mcp-client profile 启用。离线测试 `./mvnw -pl spring-ai -Dtest=McpChapterTest,SkillCatalogTest test`（待执行）。


第十至十二章：[Runtime](../docs/spring-ai/10-agent-runtime.md)、[Harness](../docs/spring-ai/11-agent-harness.md)、[Workflow](../docs/spring-ai/12-agent-workflow.md)。代码 com.dc.agent、com.dc.harness、com.dc.workflow。使用 openai,agent 或 openai,workflow profile；沿用既有模型配置。离线测试 `./mvnw -pl spring-ai -Dtest=AgentRuntimeTest,RunGuardTest,AgentWorkflowsTest test`（待执行）。
