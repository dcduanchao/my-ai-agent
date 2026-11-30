# My AI Agent

Java AI Agent 系统化学习、源码分析与工程化实践仓库。先深入 Spring AI，再使用相同案例对比 Spring AI Alibaba，后续跟进其他 JVM Agent 框架。

## 当前环境

- JDK 21 / Maven Wrapper
- Spring Boot 4.2.0 / Spring AI BOM 2.1.0
- Spring MVC / Actuator
- 基础包：com.dc；默认端口：9090

已引入 OpenAI Starter，默认关闭模型；真实模型通过 openai profile 启用，详见 ChatModel 章节。实际版本以 pom.xml 为准。

## 启动与测试

```bash
./mvnw -v
./mvnw clean verify
./mvnw spring-boot:run
curl http://localhost:9090/actuator/health
```

Windows 使用 mvnw.cmd 替代 ./mvnw。上述命令需要本地 JDK 21 和 Maven 仓库访问权限。

## 学习入口

- [学习路线](docs/roadmap.md)
- [架构与目录约定](docs/architecture.md)
- [学习进度](docs/learning-progress.md)
- [框架对比](docs/framework-comparison.md)
- [项目初始化](docs/01-project-init.md)
- [Spring AI 整体架构与核心原理](docs/02-spring-ai-architecture.md)
- [自动装配与 ChatModel 实战](docs/03-chat-model.md)
- [Spring Boot 新版项目区别](docs/新版项目区别.md)
- [AI 编程助手规范](AGENTS.md)

当前已添加 ChatModel 实战及源码笔记，待本地编译与真实模型验证；下一节：ChatClient。不要提前添加所有框架依赖。
