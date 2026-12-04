# 项目学习与开发约定

## 范围与版本
- 本仓库是 Java AI Agent 学习工程，不是一次性生成生产平台。
- 当前优先 Spring AI，然后 Spring AI Alibaba；后续 AgentScope Java、LangChain4j、LangGraph4j。
- JDK 21，Spring Boot 与 Spring AI 版本以 pom.xml 为准；未经用户同意不调整。
- 查阅对应版本官方文档及源码，避免混用旧 API 或虚构类名。无法验证时明确说明。
- 根 POM 仅聚合；各框架模块独立管理版本，不把 AI BOM 放入根 POM。未验证的框架依赖保持未引入。

## 开发方式
- 每次聚焦一个学习章节：概念、原理、架构、核心 API、代码、测试、源码调用链、最佳实践。
- 保留 spring-ai 模块内 com.dc 启动类；按功能分包，如 com.dc.chatmodel、com.dc.chatclient、com.dc.advisor、com.dc.tool。
- 优先构造器注入、简单可运行示例、必要中文注释；不做过度抽象。
- Java 源码、测试和文档示例中的局部变量一律显式声明类型，避免使用 `var`。
- REST 路径按模块划分；同步 JSON 与 SSE 分开设计。
- 已预建所有学习模块和章节文档；优先使用已有路径，不重复创建工程或空业务类。
- 修改前阅读 README、POM、当前章节及学习进度；修改后更新对应文档。
- 执行 Maven 编译与测试；未执行或失败必须明确说明，不能标记为通过。

## 安全与测试
- API Key 仅通过环境变量或未跟踪的本地配置提供，禁止提交和记录密钥。
- 默认测试不得调用收费模型；真实模型测试单独启用。
- 工具调用应限制权限、次数、超时和预算；有副作用操作需要审批与幂等设计。
- 文档采用中文 Markdown，图优先 Mermaid，表格保留可复制源码；每个模块的章节放 docs/<模块名>/，代码和文档路径一一对应。

## 当前任务
Memory / Session 源码笔记、示例及离线测试已编写，先执行 ./mvnw -pl spring-ai -am verify。下一章 Embedding / Vector Store / RAG：使用现有 docs/spring-ai/08-embedding-vector-store-rag.md，不修改框架版本。
