# 架构与目录约定

现阶段维持单 Maven 工程，保留现有 com.dc 根包和启动类。未来其他框架使用独立工程，避免 BOM 冲突。

```text
my-ai-agent/
├── pom.xml
├── README.md
├── AGENTS.md
├── docs/
├── src/main/java/com/dc/
│   ├── MyAiAgentApplication.java
│   ├── chatmodel/     # 后续按章节创建
│   ├── chatclient/
│   ├── advisor/
│   ├── tool/
│   ├── memory/
│   ├── context/
│   ├── rag/
│   ├── mcp/
│   ├── agent/
│   ├── harness/
│   └── workflow/
├── src/main/resources/
└── src/test/java/com/dc/
```

上述功能包为规划，并非全部已创建。每个功能包按需包含 controller、service、dto、config，测试保持相同包路径。

```mermaid
flowchart TD
    API[REST / SSE] --> Agent[Agent / Workflow]
    Agent --> Client[ChatClient / Advisor]
    Client --> Model[ChatModel]
    Model --> LLM[模型服务]
    Client --> Tools[Tools / MCP]
    Client --> Context[Memory / RAG]
```

图为目标逻辑架构，非当前实际运行调用链。现阶段只保留基础 Web 和 Actuator。
