# Java AI Agent 学习路线

每章交付：原理说明、可运行示例、测试、源码调用链与总结。按实际依赖版本验证 API。

## 第一阶段：Spring AI

1. [Spring AI 整体架构](02-spring-ai-architecture.md)、自动装配、LLM 消息与 Token。
2. [ChatModel](03-chat-model.md)：模型配置、Prompt、Options、ChatResponse、同步及流式调用。
3. ChatClient：Builder、模板、多模型、结构化输出、SSE。
4. Advisor：责任链、顺序、自定义 Advisor、源码。
5. Tool Calling：工具定义、注册、执行、工具循环、动态工具检索。
6. Memory 与 Context Engineering：会话、上下文压缩、召回、预算、持久化。
7. Embedding、Vector Store、RAG：文档处理、检索、重排序与评估。
8. MCP 与 Skills：协议、Client/Server、动态发现、按需加载。
9. Agent Runtime：ReAct、Agent Loop、终止条件、人工审批、Guardrails。
10. Agent Harness：上下文、工具权限、状态、预算、恢复、评估。
11. Agent Workflow：顺序、并行、路由、Supervisor、Handoff、评估优化、规划执行。

## 第二阶段：Spring AI Alibaba

ReactAgent、Hook/Interceptor、StateGraph、条件边、子图、Checkpoint、中断恢复、多 Agent。使用与 Spring AI 相同的案例对比 API、运行机制及工程能力，先验证版本兼容性。

## 第三阶段：横向跟进

AgentScope Java → LangChain4j → LangGraph4j → Google ADK Java → Embabel / Koog；参考 Python LangGraph、Temporal。

## 第四阶段：工程实践

对话系统 → 企业 RAG → MCP 工具中心 → 自主 Agent → 多 Agent 编排 → JVM 智能运维 Agent（Prometheus、Grafana、日志、诊断、审批）。

官方资料：[Spring AI](https://docs.spring.io/spring-ai/reference/) · [Spring AI Alibaba](https://java2ai.com/)。
