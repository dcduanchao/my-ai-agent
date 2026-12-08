# MCP Server

第九章独立 MCP Server 模块，JDK 21、Spring Boot 4.2.0、Spring AI 2.1.0。使用 WebMVC + Streamable HTTP，默认启用，只绑定 127.0.0.1:9091。不依赖 spring-ai 模块、ChatModel、EmbeddingModel、Ollama、Qdrant 或 API Key。

## 启动和构建（仓库根目录）

```bash
./mvnw -pl mcp-server spring-boot:run
./mvnw -pl mcp-server clean verify
./mvnw -pl mcp-server clean package
java -jar mcp-server/target/mcp-server-0.0.1-SNAPSHOT.jar
```

run 和 java -jar 是两种可选启动方式，不要同时占用 9091。IDEA 直接运行 com.dc.mcp.server.McpServerApplication。

服务地址：http://127.0.0.1:9091/mcp 。只提供 @McpTool multiply，接受两个 int，返回 long。默认关闭普通 ToolCallback 自动转换。MCP 端点不是普通 REST 工具接口，客户端应初始化协议会话后发现和调用工具。

另一个终端启动 Client（沿用原 openai 模型与向量配置）：

```bash
./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai,mcp-client
curl -H 'Content-Type: text/plain' -d '请使用乘法工具计算6乘7' http://localhost:9090/api/mcp/chat
```

测试：McpCalculatorTest 不依赖模型；真实协议联调与 Maven 验证待执行。服务端无生产身份认证，不应暴露公网。

[第九章完整学习文档](../docs/spring-ai/09-mcp-skills.md)
