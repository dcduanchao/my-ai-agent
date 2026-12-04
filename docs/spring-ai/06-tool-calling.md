# 06 Tool Calling 与 ToolCallingAdvisor

基线 JDK 21 / Spring Boot 4.2.0 / Spring AI 2.1.0，官方 v2.1.0 源码。保留已有依赖及 CLI，不修改 POM。Java 示例显式声明局部变量类型。

## 6.1 原理与架构

模型选择工具并生成 JSON 参数，应用实际执行，再将结果作为 TOOL 消息反馈模型。工具定义不是执行权限，模型输出不是可信输入。

```mermaid
flowchart TD
    C[ChatClient] --> A[ToolCallingAdvisor]
    A --> M[ChatModelCallAdvisor / StreamAdvisor]
    M --> L[ChatModel]
    A --> G[ToolCallingManager]
    G --> T[ToolCallback]
    T --> J[MethodToolCallback]
    T --> F[FunctionToolCallback]
    G --> R[ToolExecutionResult]
    R --> A
```

```mermaid
classDiagram
    class ToolCallback {
        <<interface>>
        +getToolDefinition() ToolDefinition
        +getToolMetadata() ToolMetadata
        +call(String) String
        +call(String, ToolContext) String
    }
    class ToolDefinition {
        <<interface>>
        +name() String
        +description() String
        +inputSchema() String
    }
    class ToolMetadata {
        <<interface>>
        +returnDirect() boolean
        +requiresConfirmation() boolean
    }
    ToolCallback <|.. MethodToolCallback
    ToolCallback <|.. FunctionToolCallback
    ToolCallback --> ToolDefinition
    ToolCallback --> ToolMetadata
    ToolCallingManager <|.. DefaultToolCallingManager
    ToolCallingAdvisor --> ToolCallingManager
    DefaultToolCallingManager --> ToolCallback
    DefaultToolCallingManager --> ToolExecutionResult
```

## 6.2 核心接口

| 类型 | 职责 |
|---|---|
| ToolDefinition | 名称、描述、JSON Schema |
| ToolMetadata | returnDirect、requiresConfirmation |
| ToolCallback | JSON 输入、上下文、字符串输出 |
| ToolContext | 应用内部参数，不自动进入模型 Schema |
| ToolCallingChatOptions | callbacks、toolContext |
| ToolExecutionResult | conversationHistory、returnDirect |

```markdown
| 类型 | 职责 |
|---|---|
| ToolDefinition | 名称、描述、JSON Schema |
| ToolMetadata | returnDirect、requiresConfirmation |
| ToolCallback | JSON 输入、上下文、字符串输出 |
| ToolContext | 应用内部参数，不自动进入模型 Schema |
| ToolCallingChatOptions | callbacks、toolContext |
| ToolExecutionResult | conversationHistory、returnDirect |
```

ToolCallback.call(String, ToolContext) 默认委托 call(String)，实现需要显式支持 context。ToolContext 的 Map 是不可修改视图，不保证深层不可变。@Tool 提供 name、description、returnDirect、requiresConfirmation、resultConverter；@ToolParam 默认 required=true，提供 description。Schema 是输入描述，不代替业务校验。示例 multiply 的 Schema 主要包含整数 a、b 与 required，实际生成值在测试/Debug 查看。

```java
ToolCallback[] callbacks = ToolCallbacks.from(new CalculatorTools());
ToolDefinition definition = callbacks[0].getToolDefinition();
```

## 6.3 注册和执行

2.1 推荐 ChatClient.tools(Object...) / defaultTools(Object...)，支持注解对象、ToolCallback、ToolCallbackProvider 及相应集合；旧 toolCallbacks 重载已废弃。DefaultChatClientRequestSpec.tools 分类，POJO 经 ToolCallbacks.from -> MethodToolCallbackProvider -> ToolDefinitions.from -> JsonSchemaGenerator.generateForMethodInput，ToolMetadata.from(Method) 读取注解，建立 MethodToolCallback。DefaultChatClientUtils 在模型 options builder 支持 ToolCallingChatOptions.Builder 时组装 callbacks/context、校验工具重名。普通 ChatOptions 不能进入工具循环。

MethodToolCallback.call -> validateToolContextSupport -> extractToolArguments -> buildMethodArguments -> callMethod -> resultConverter.convert。Jackson 3 JsonHelper 将 JSON 反序列化为 Map，再按反射参数名称和类型转换；ToolContext 参数由应用注入，不来自模型 JSON。泛型参数按 Type 转换。反射 InvocationTargetException 包装为 ToolExecutionException。FunctionToolCallback 支持 Function/BiFunction/Consumer/Supplier，以 inputType 生成 schema，JsonHelper 直接反序列化输入类型，调用函数并转换结果。默认 converter 对一般对象返回 JSON；void 方法返回 JSON 字符串 Done。异常处理器默认对包装的 RuntimeException 返回错误文本，部分异常按配置重新抛出，不能把所有错误当作正常结果。避免暴露内部异常详情。

## 6.4 Manager 源码

ToolCallingManager.resolveToolDefinitions 从 options 中获取定义，executeToolCalls 接收 Prompt、ChatResponse，可额外传 ToolCallDecisions。DefaultToolCallingManager.doExecuteToolCalls 找到首个包含工具调用的 Generation，构建 ToolContext，执行 executeToolCall，追加 assistant 与 tool response 至 history（恢复时避免重复追加相同末尾 assistant）。

executeToolCall 先检查整批审批，再逐个判断拒绝、次数上限、参数默认值、工具解析、调用及结果转换；默认仅允许 prompt 中注册的工具，resolutionFallbackEnabled 默认 false。调用工具的 Observation 关联父 observation。空参数默认 {}。ToolResponseMessage 保留调用 id/name/result；2.1 内部通过 ToolResultPart 表达，AssistantMessage.getToolCalls 仅返回完整 ToolCallPart，流式片段需先聚合。returnDirect 由执行工具的 metadata 合并，存在拒绝时不能直接返回。

```mermaid
sequenceDiagram
    participant U as User
    participant A as ToolCallingAdvisor
    participant M as ChatModel
    participant G as ToolCallingManager
    participant T as ToolCallback
    U->>A: Prompt
    A->>M: copy chain / tools
    M-->>A: Assistant ToolCallPart
    A->>G: executeToolCalls
    G->>T: call(JSON, ToolContext)
    T-->>G: JSON result
    G-->>A: history + returnDirect
    A->>M: copy chain / updated history
    M-->>A: final text
    A-->>U: response
```

## 6.5 ToolCallingAdvisor 源码

默认 Order = HIGHEST_PRECEDENCE + 300。DefaultChatClientRequestSpec.buildAdvisorChain 自动注册（禁用或存在 ToolAdvisor 时跳过），最多一个 ToolAdvisor。同步 adviseCall 在 options 不支持工具时透传；否则 doInitializeLoop -> doBeforeCall -> copy(this).nextCall -> doAfterCall -> usage accumulation -> eligibility check -> manager.executeToolCalls -> update instructions -> do-while。每轮复制后缀，不重复执行外层 Advisor；全轮 history 用于限制计数，即使下游 memory 裁剪转发消息。默认 memory 在工具循环外，自动注册时发现下游 MemoryAdvisor 则禁用内部历史转发。

流式 adviseStream -> internalStream -> streamWithToolCallResponses -> handleToolCallRecursion -> internalStream。每轮聚合响应，concatWith 延迟处理工具调用，阻塞工具执行调度到 boundedElastic。普通完整工具请求块被过滤，审批暂停块保留；前面文本可能已发出。UsageAccumulator 累积多轮用量。不能对已消费 chain 再 nextCall；每轮 copy(this)。

```mermaid
flowchart TD
    A[初始化] --> B[复制后缀并调用模型]
    B --> C{需要工具}
    C -->|否| Z[最终响应]
    C -->|是| D{需要审批}
    D -->|是| P[暂停并返回待审批 ID]
    D -->|否| E{次数超限}
    E -->|是 THROW| Z
    E -->|否| F[执行工具]
    F --> G{returnDirect}
    G -->|是| Z
    G -->|否| H[更新 history]
    H --> B
```

## 6.6 执行限制与审批

DefaultToolCallingManager 默认每工具 40 次、每轮用户请求总计 150 次。ToolCallLimits 从最后 UserMessage 起统计历史 ToolResponseMessage，再累计本批；不是全局配额或模型轮次限制。maxCallsPerTool(int)、maxCallsPerTool(name,int)、maxTotalToolCalls(int)、excludeToolFromLimit(name)（仅排除单工具限制）可配置。默认 THROW，Advisor 捕获 ToolCallLimitExceededException 并返回 finishReason=toolCallLimitExceeded；RETURN_ERROR_RESPONSE 跳过超限工具并返回错误结果，不能保证模型循环结束。实际业务还应设置整体 deadline、模型轮次、预算、权限和幂等控制。本章仅本地纯计算，无外部 I/O。

requiresConfirmation=true 默认由 ToolCallConfirmationPolicy.fromToolMetadata 生效。任一工具待批准则整个 batch 在执行前暂停。Advisor 返回元数据，ToolCallDecisions.awaitingDecision(response) 取得 ID（缺失/重复 ID 时以 #位置为 key）。恢复时应用保存原 Prompt 和响应，向 manager.executeToolCalls(prompt,response,decisions) 提交覆盖整批的决策；allow 必须对应原 prompt 的工具；deny 不执行工具而返回拒绝消息。恢复模型推理需要应用另行构造请求，不是自动恢复原 Flux。审批应绑定用户、调用内容、时效及幂等键，禁止模型自行批准。本章只演示 manager 决策，不实现持久化审批端点。

returnDirect=true 时工具结果直接转成 Generation，finishReason=returnDirect，正常单工具不再调用模型。多工具不能仅凭一个 returnDirect 就结束。业务错误与工具结果仍需校验。

## 6.7 实战与测试

- [CalculatorTools](../../spring-ai/src/main/java/com/dc/tool/CalculatorTools.java)：注解工具，普通、直接返回、审批。
- [ToolCallingService](../../spring-ai/src/main/java/com/dc/tool/ToolCallingService.java)：真实 Advisor/Manager、方法与函数工具、服务端 context；openai profile。
- [ToolCallingTest](../../spring-ai/src/test/java/com/dc/tool/ToolCallingTest.java)：6 项离线测试，真实 Callback/Manager/Advisor/ChatClient，Mockito ChatModel。验证工具结果、第二轮 Prompt、流式、直接返回、限制与审批。没有实际模型调用。
- 选择 Service 而不新增 REST 接口，审批工具为纯计算演示，不涉及外部副作用。

```bash
./mvnw -pl spring-ai -Dtest=ToolCallingTest test
./mvnw -pl spring-ai -am verify
```

本次容器 JDK 21 可用，mvn 不在 PATH，GitHub DNS 解析失败，未取得可执行 Maven 工作树及依赖。第六章编译及测试未执行。第五章的通过记录保留，不视作本次验证。

## 6.8 IDEA Debug

从 ToolCallingTest.actualToolResultIsSentBackForSecondModelRound 开始：DefaultChatClientRequestSpec.tools -> MethodToolCallbackProvider.getToolCallbacks -> ToolDefinitions.from -> DefaultChatClientUtils.toChatClientRequest -> ToolCallingAdvisor.adviseCall -> DefaultAroundAdvisorChain.copyAdvisorsAfter -> ChatModelCallAdvisor.adviseCall -> DefaultToolCallingManager.doExecuteToolCalls / executeToolCall -> MethodToolCallback.call / callMethod -> ToolExecutionResult.conversationHistory -> 下一轮模型。观察 toolCallbacks、inputSchema、arguments、fullTurnHistory、toolCallCounts、returnDirect。流式在 internalStream、streamWithToolCallResponses、handleToolCallRecursion 设置断点。审批在 getAwaitingConfirmationIds、checkDecisions 设置断点。限制在 ToolCallLimits.check 设置断点。

## 6.9 官方源码

- [ToolCallback](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/ToolCallback.java)
- [Tool](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/annotation/Tool.java)
- [ToolParam](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/annotation/ToolParam.java)
- [ToolDefinition](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/definition/ToolDefinition.java)
- [ToolMetadata](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/metadata/ToolMetadata.java)
- [MethodToolCallback](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/method/MethodToolCallback.java)
- [MethodToolCallbackProvider](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/method/MethodToolCallbackProvider.java)
- [FunctionToolCallback](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/function/FunctionToolCallback.java)
- [ToolDefinitions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/support/ToolDefinitions.java)
- [ToolCallbacks](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/support/ToolCallbacks.java)
- [ToolContext](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/chat/model/ToolContext.java)
- [ToolCallingChatOptions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallingChatOptions.java)
- [ToolCallingManager](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallingManager.java)
- [DefaultToolCallingManager](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/DefaultToolCallingManager.java)
- [ToolExecutionResult](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolExecutionResult.java)
- [ToolCallLimits](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallLimits.java)
- [ToolCallDecisions](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallDecisions.java)
- [ToolCallDecision](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallDecision.java)
- [ToolCallConfirmationPolicy](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/model/tool/ToolCallConfirmationPolicy.java)
- [DefaultToolExecutionExceptionProcessor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/tool/execution/DefaultToolExecutionExceptionProcessor.java)
- [ToolCallingAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/advisor/ToolCallingAdvisor.java)
- [DefaultChatClient](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-client-chat/src/main/java/org/springframework/ai/chat/client/DefaultChatClient.java)

## 6.10 原 CLI 笔记（历史记录）

以下保留原章节历史笔记；当前 main 的 ToolService 只包含 getCurrentDateTime，原 Shell/桌面写入及对应测试路径已不存在，不能按历史命令认为可运行。本章不恢复这些工具。

CLI 示例中的 `shellCommandTool` 接受三个只读命令。`pwd` 返回 CLI 进程的当前工作目录，`ls` 和 `dir` 列出该目录的文件名。每次调用最多执行一条预定义命令，超时为 5 秒，最多保留 8192 字节的输出。带参数或拼接的命令会返回错误提示。[ToolService.java](../../spring-cli/src/main/java/com/dc/service/ToolService.java)

### 桌面写入示例

在 `spring-cli` 对话中输入“在桌面新建 学习笔记.md，内容是：今天学会了 Spring AI 的工具调用。”模型调用 `writeDesktopFile(fileName, content)` 后，终端会展示目标路径和完整正文。输入 `y` 后，工具以 UTF-8 编码新建文件并把结果返回给模型。同名文件保留原内容，每轮对话最多确认一次写入，正文上限为 16 KiB。[DesktopFileTool.java](../../spring-cli/src/main/java/com/dc/service/DesktopFileTool.java)

默认桌面路径是当前用户主目录下的 `Desktop`。如果 Windows 将桌面迁到了 OneDrive 或其他磁盘，在启动 CLI 的同一个 PowerShell 窗口运行以下命令即可使用系统登记的桌面位置。

```powershell
$env:DC_DESKTOP_DIR = [Environment]::GetFolderPath('DesktopDirectory')
```

## 测试与总结

离线测试使用临时目录模拟桌面，运行命令为 `./mvnw -pl spring-cli -Dtest=DesktopFileToolTest test`。[DesktopFileToolTest.java](../../spring-cli/src/test/java/com/dc/service/DesktopFileToolTest.java)

从仓库根目录运行 `./mvnw -pl spring-cli -Dtest=ToolServiceTest test` 可直接验证工具返回值及输入限制，无需调用模型。[ToolServiceTest.java](../../spring-cli/src/test/java/com/dc/service/ToolServiceTest.java)


下一章：[Memory / Context Engineering](07-memory-context.md)。
