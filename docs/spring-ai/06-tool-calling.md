# Spring AI · tool calling

状态：待学习（预建章节，不代表已经实现或验证）。

## 学习目标

待补充。

## 核心原理与架构

待补充。

## 实战代码与源码分析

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
