# 项目学习与开发约定

## 范围与版本
- 本仓库是 Java AI Agent 学习工程，不是一次性生成生产平台。
- 当前优先 Spring AI，然后 Spring AI Alibaba；后续 AgentScope Java、LangChain4j、LangGraph4j。
- JDK 21，Spring Boot 与 Spring AI 版本以 pom.xml 为准；未经用户同意不调整。
- 查阅对应版本官方文档及源码，避免混用旧 API 或虚构类名。无法验证时明确说明。
- Alibaba 后续独立工程或独立模块管理版本，不在当前基础 POM 混入其 BOM。

## 开发方式
- 每次聚焦一个学习章节：概念、原理、架构、核心 API、代码、测试、源码调用链、最佳实践。
- 保留 com.dc 启动类；按功能分包，如 com.dc.chatmodel、com.dc.chatclient、com.dc.advisor、com.dc.tool。
- 优先构造器注入、简单可运行示例、必要中文注释；不做过度抽象。
- REST 路径按模块划分；同步 JSON 与 SSE 分开设计。
- 不提前创建无实际内容的业务类或引入不必要依赖。
- 修改前阅读 README、POM、当前章节及学习进度；修改后更新对应文档。
- 执行 Maven 编译与测试；未执行或失败必须明确说明，不能标记为通过。

## 安全与测试
- API Key 仅通过环境变量或未跟踪的本地配置提供，禁止提交和记录密钥。
- 默认测试不得调用收费模型；真实模型测试单独启用。
- 工具调用应限制权限、次数、超时和预算；有副作用操作需要审批与幂等设计。
- 文档采用中文 Markdown，图优先 Mermaid，表格保留可复制源码。

## 当前任务
完成初始化后进入 ChatModel 章节，具体顺序见 docs/roadmap.md。
