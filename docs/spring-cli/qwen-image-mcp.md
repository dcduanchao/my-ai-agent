# 在 spring-cli 中调用 Qwen Image

`spring-cli` 的默认 `openai` profile 已配置 Qwen Image Space。启动时，Spring AI MCP 客户端通过 Streamable HTTP 连接 Space。CLI 的 `ChatClient` 从 `ToolCallbackProvider` 获取远程工具。连接配置见 [application-openai.properties](../../spring-cli/src/main/resources/application-openai.properties)，注册代码见 [SpringCliInitNew.java](../../spring-cli/src/main/java/com/dc/SpringCliInitNew.java)。

| Space 公布的工具名 | 用途 |
| --- | --- |
| `qwen_image_21_uncensored_generate` | 根据文字描述生成图片 |
| `qwen_image_21_uncensored_edit` | 根据输入图片和文字描述编辑图片 |

需要以 Hugging Face 账号身份调用时，设置环境变量 `HF_TOKEN`，或在已被 Git 忽略的 `spring-cli/application-local.properties` 中添加 `HF_TOKEN=<你的 token>`，然后重启 CLI。填写原始 token 即可，客户端会为 `qwen-image` 连接的请求添加 `Authorization: Bearer <token>`。未设置、空字符串或纯空白值均使用匿名请求。

在 JDK 21 环境下，准备好 CLI 原有的聊天模型凭据和 MySQL 会话库，从仓库根目录运行：

```powershell
.\mvnw.cmd -pl spring-cli spring-boot:run
```

出现输入提示后，可以输入「请使用 Qwen Image 生成一张水彩风格的海边灯塔图，并返回结果」。CLI 会在回复后的工具统计中显示实际调用的工具名。图像生成与编辑取决于 Space 的可用性和 GPU 配额。
