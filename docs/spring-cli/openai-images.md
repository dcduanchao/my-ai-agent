# 在 spring-cli 中生成和修改图片

在启动 CLI 的工作目录下创建已被 Git 忽略的 `application-local.properties`。可使用 OpenAI 官方地址，也可填写支持 OpenAI Images 协议的第三方网关和对应密钥：

```properties
skill.image.url=https://gateway.example.com/v1
skill.image.key=${SKILL_IMAGE_KEY}
skill.image.model=gpt-image-1
```

`skill.image.url` 填写包含版本路径的 API 基址，默认是 `https://api.openai.com/v1`。也支持以 `/images/generations` 或 `/images/edits` 结尾的完整地址。工具从同一基址分别请求这两个端点。模型名可换成网关提供的图像模型。也可以直接设置环境变量 `SKILL_IMAGE_URL`、`SKILL_IMAGE_KEY`、`SKILL_IMAGE_MODEL`，重启 CLI 后生效。

CLI 将这三项配置传入 Shell 子进程。技能中的 `generateImage` 和 `editImage` 表示两种 HTTP 操作。Linux/macOS 可使用 Bash 和 curl；Windows 可使用 PowerShell 的 .NET HTTP 客户端。

- **生图**：输入「用 OpenAI 生图，画一张横版水彩灯塔」。Shell 直接向 `/images/generations` 提交 JSON。
- **改图**：输入「把 `photos/lighthouse.png` 的天空改成星空，保留灯塔」。Shell 直接向 `/images/edits` 提交 multipart 表单，`image` 字段携带文件内容。

服务返回 Base64 时，CLI 把图片保存到 **CLI 进程启动时的工作目录** 下的 `output/`。例如，在 IDE 中将 Working directory 设为 `D:\mywork\my-ai-agent`，生图和改图都会保存到 `D:\mywork\my-ai-agent\output\`。启动时确定的绝对路径通过 `SKILL_IMAGE_OUTPUT_DIR` 传给 Shell。服务直接返回图片链接时，CLI 返回该链接。[技能说明](../../spring-cli/src/main/resources/.agent/skills/image-gen-skill/SKILL.md)
