# 第一章前置：Project Init

## 初始化范围

保留原有 Maven Wrapper、com.dc.MyAiAgentApplication、Spring Boot 测试及新版项目区别笔记。统一 Spring AI BOM 版本属性，移除当前 POM 中尚未使用的 Alibaba BOM；原版本 2.1.0.1 仅作为历史参考，后续重新确认兼容性。

模型 Starter 暂不启用，第一章根据模型服务选择后再引入。这样初始化阶段不依赖 API Key。

## 验证

```bash
./mvnw -v
./mvnw clean verify
./mvnw -pl spring-ai spring-boot:run
curl http://localhost:9090/actuator/health
```

配置继续使用已有 application.properties，端口 9090。后续需要环境隔离时再增加 profile 配置，不同时维护重复 YAML 与 properties。

## 下一章

Spring AI 整体架构、自动装配、ChatModel 同步与流式调用、Prompt、ChatOptions、ChatResponse 与源码分析。

> 本文记录原始初始化过程。当前已迁移为 Maven 多模块，实际代码及 POM 位于 spring-ai/，以[总架构](../architecture.md)为准。
