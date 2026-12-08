# 学习进度

- [x] 创建 GitHub 仓库及 Spring Boot 基础工程
- [x] 建立学习路线与项目规范
- [x] 整理 Spring AI BOM，延后 Alibaba BOM
- [x] Maven 多模块及对应章节文档目录预建
- [ ] 多模块 Reactor 构建验证
- [ ] 本地 JDK 21 与 Maven Wrapper 验证
- [ ] Maven clean verify
- [ ] 启动及 health 接口验证
- [x] Spring AI 整体架构理论笔记（[章节](spring-ai/02-spring-ai-architecture.md)）
- [x] Spring AI 自动装配源码笔记与 ChatModel 示例代码（[章节](spring-ai/03-chat-model.md)）
- [ ] ChatModel 单元测试、编译及真实模型验证
- [x] MessagePart、ToolCall、ChatOptions 源码笔记及测试示例
- [ ] MessageStructureTest 本地运行验证
- [x] ChatClient 与结构化输出源码笔记及实战代码（[章节](spring-ai/04-chat-client.md)）
- [ ] ChatClientTest 本地执行及真实模型验证
- [x] Advisor 源码笔记、实战与离线测试代码（[章节](spring-ai/05-advisor.md)）
- [x] AdvisorTest 本地执行及 spring-ai 模块 Maven verify 验证
- [x] Tool Calling 源码笔记、实战及离线测试代码（[章节](spring-ai/06-tool-calling.md)）
- [ ] ToolCallingTest 本地执行及 Maven verify 验证
- [x] Memory / Session / Context Engineering 源码笔记及离线测试代码（[章节](spring-ai/07-memory-context.md)）
- [ ] SessionMemoryTest、LegacyMemoryTest 本地执行及 Maven verify 验证
- [x] Embedding / Vector Store / RAG 源码笔记及离线测试代码（[章节](spring-ai/08-embedding-vector-store-rag.md)）
- [x] RagTest 本地执行及 Maven verify 验证，覆盖知识库与文档组合筛选
- [x] Ollama / Qwen3-Embedding 接入配置及可选测试代码
- [ ] OllamaEmbeddingTest 真实本地模型验证
- [x] RAG REST Controller 及 MVC 离线测试代码
- [ ] RagControllerTest 执行验证
- [x] MCP / Skills 源码笔记、示例及离线测试代码（[章节](spring-ai/09-mcp-skills.md)）
- [x] 第九章 MCP Server 拆分至独立 [mcp-server](../mcp-server/README.md) Maven 模块
- [ ] McpCalculatorTest、McpChapterTest、SkillCatalogTest、MCP 联调及 Maven verify 验证
- [x] [Agent Runtime](spring-ai/10-agent-runtime.md) 源码笔记、示例与离线测试
- [x] [Agent Harness](spring-ai/11-agent-harness.md) 笔记、预算与观测示例及离线测试
- [x] [Workflow / Multi-Agent](spring-ai/12-agent-workflow.md) 五类工作流及离线测试代码
- [ ] AgentRuntimeTest、RunGuardTest、AgentWorkflowsTest 编译执行及真实模型验证
- [ ] Spring AI Alibaba 对比
- [ ] 企业级工程化

当前下一步：执行 Spring AI 所有待验证测试及 Maven verify，随后按 roadmap 学习 Spring AI Alibaba。只有实际测试通过才勾选验证项。
