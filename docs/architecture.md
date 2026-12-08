# Maven 多模块架构

根 POM 为 packaging=pom 的聚合工程，不统一继承 Spring Boot 或 AI BOM。各框架独立选择兼容版本；当前 spring-ai 保留自己的 Spring Boot Parent，其余模块暂继承根 POM 的 Java 21 基础配置，无未验证框架依赖。聚合和继承是两个不同概念。

```text
my-ai-agent/
├── pom.xml                       # Maven reactor
├── README.md / AGENTS.md
├── .mvn / mvnw / mvnw.cmd
├── spring-ai/
├── mcp-server/                   # 第九章独立 MCP Server
├── spring-ai-alibaba/
├── agentscope-java/
├── langchain4j/
├── langgraph4j/
├── google-adk/
├── embabel/
├── koog/
├── agent-engineering/
└── docs/
    ├── architecture.md
    ├── roadmap.md
    ├── learning-progress.md
    ├── framework-comparison.md
    ├── spring-ai/
    ├── spring-ai-alibaba/
    ├── agentscope-java/
    ├── langchain4j/
    ├── langgraph4j/
    ├── google-adk/
    ├── embabel/
    ├── koog/
    └── agent-engineering/
```

## 代码与文档一一对应

每个模块拥有 pom.xml、README.md、src/main/java、src/main/resources、src/test/java；章节文件放在 docs/<模块名>/，按学习顺序编号。预建模块以 .gitkeep 保留目录，不提前创建无意义业务类；实际学习时填充已建模块与文档。Spring AI 现有 com.dc 代码、配置、测试完整迁移，仍使用 9090 和 openai profile。

```mermaid
flowchart TD
    Root["my-ai-agent · Maven aggregator"]
    Root --> MS["mcp-server"]
    MS -.-> D0
    Root --> M0["spring-ai"]
    M0 -->|MCP HTTP| MS
    M0 -.-> D0["docs/spring-ai"]
    Root --> M1["spring-ai-alibaba"]
    M1 -.-> D1["docs/spring-ai-alibaba"]
    Root --> M2["agentscope-java"]
    M2 -.-> D2["docs/agentscope-java"]
    Root --> M3["langchain4j"]
    M3 -.-> D3["docs/langchain4j"]
    Root --> M4["langgraph4j"]
    M4 -.-> D4["docs/langgraph4j"]
    Root --> M5["google-adk"]
    M5 -.-> D5["docs/google-adk"]
    Root --> M6["embabel"]
    M6 -.-> D6["docs/embabel"]
    Root --> M7["koog"]
    M7 -.-> D7["docs/koog"]
    Root --> M8["agent-engineering"]
    M8 -.-> D8["docs/agent-engineering"]
```

## 构建方式（仓库根目录）

```bash
./mvnw clean verify
./mvnw -pl mcp-server,spring-ai -am clean verify
./mvnw -pl spring-ai spring-boot:run
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai
```

根项目本身不可作为 Spring Boot 应用启动。预建模块不代表框架已接入；Koog 的 Kotlin 插件与依赖在学习时配置，Python LangGraph 仅作工程化目录中的对比文档。无跨框架代码依赖，避免 BOM 冲突。独立 mcp-server 模块仅引入 MCP Server Starter，不依赖 spring-ai 模块，通过 9091 /mcp 与 Client 通信；共用第九章文档。拆分尚待实际 Maven 构建验证。
