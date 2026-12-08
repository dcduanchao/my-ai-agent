# My AI Agent

Java AI Agent 学习、源码分析及工程实践 Maven 多模块仓库。先深入 Spring AI，再对比 Alibaba，后续模块与文档已预建。

## 模块导航

| Maven 模块 | 学习文档 | 状态 |
|---|---|---|
| [spring-ai](spring-ai/README.md) | [Spring AI](docs/spring-ai/README.md) | 当前学习 |
| [mcp-server](mcp-server/README.md) | [第九章 MCP](docs/spring-ai/09-mcp-skills.md) | 独立服务端 |
| [spring-ai-alibaba](spring-ai-alibaba/README.md) | [Spring AI Alibaba](docs/spring-ai-alibaba/README.md) | 已预建，待接入 |
| [agentscope-java](agentscope-java/README.md) | [AgentScope Java](docs/agentscope-java/README.md) | 已预建，待接入 |
| [langchain4j](langchain4j/README.md) | [LangChain4j](docs/langchain4j/README.md) | 已预建，待接入 |
| [langgraph4j](langgraph4j/README.md) | [LangGraph4j](docs/langgraph4j/README.md) | 已预建，待接入 |
| [google-adk](google-adk/README.md) | [Google ADK Java](docs/google-adk/README.md) | 已预建，待接入 |
| [embabel](embabel/README.md) | [Embabel](docs/embabel/README.md) | 已预建，待接入 |
| [koog](koog/README.md) | [Koog (JVM)](docs/koog/README.md) | 已预建，待接入 |
| [agent-engineering](agent-engineering/README.md) | [Agent 工程化 / Temporal](docs/agent-engineering/README.md) | 已预建，待接入 |

## 当前环境及启动

JDK 21，Spring AI 模块使用 Spring Boot 4.2.0、Spring AI 2.1.0、Spring MVC、Actuator、端口 9090。独立 mcp-server 模块使用相同版本，默认监听 127.0.0.1:9091，其他预建框架模块按学习路线接入。

```bash
./mvnw -v
./mvnw clean verify
./mvnw -pl spring-ai -am clean verify
./mvnw -pl spring-ai spring-boot:run
./mvnw -pl mcp-server spring-boot:run
curl http://localhost:9090/actuator/health
```

Windows 使用 `mvnw.cmd`。真实模型的 Key 可写入模块目录下的本地配置文件，配置与启动命令见 [Spring AI 模块说明](spring-ai/README.md)。

## 总体文档

- [架构](docs/architecture.md)
- [学习路线](docs/roadmap.md)
- [学习进度](docs/learning-progress.md)
- [框架对比](docs/framework-comparison.md)
- [AI 助手规范](AGENTS.md)

第八章：[Embedding / Vector Store / RAG](docs/spring-ai/08-embedding-vector-store-rag.md) 源码笔记、离线测试及 Ollama Qwen3-Embedding 接入已编写，第六至八章编译及测试待验证。第九章：[MCP / Agent Skills](docs/spring-ai/09-mcp-skills.md) 笔记、示例及离线测试代码已编写，待验证。第十至十二章：[Agent Runtime](docs/spring-ai/10-agent-runtime.md)、[Agent Harness](docs/spring-ai/11-agent-harness.md)、[Workflow](docs/spring-ai/12-agent-workflow.md) 笔记、示例及离线测试已编写，待验证。Spring AI 十二章内容已填充；验证后再进入 Spring AI Alibaba。
