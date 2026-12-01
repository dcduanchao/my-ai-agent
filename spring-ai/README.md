# Spring AI

当前学习模块，保留 JDK 21、Spring Boot 4.2.0、Spring AI 2.1.0。

- [对应学习文档](../docs/spring-ai/README.md)
- [总学习路线](../docs/roadmap.md)

从仓库根目录执行 `./mvnw -pl spring-ai -am verify`。
真实模型启动：`./mvnw -pl spring-ai spring-boot:run -Dspring-boot.run.profiles=openai`（需环境变量 OPENAI_API_KEY）。

第五章：[Advisor 责任链](../docs/spring-ai/05-advisor.md)，代码位于 `com.dc.advisor`；离线测试 `./mvnw -pl spring-ai -Dtest=AdvisorTest test`（待执行）。
