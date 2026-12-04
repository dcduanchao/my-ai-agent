package com.dc;


import com.dc.config.ToolMonitorAdvisor;
import com.dc.service.ToolService;
import jakarta.annotation.Resource;
import org.springaicommunity.agent.exec.LocalExecBackend;
import org.springaicommunity.agent.tools.FileSystemTools;
import org.springaicommunity.agent.tools.ShellTools;
import org.springaicommunity.agent.tools.SkillsTool;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.session.advisor.SessionAdvisors;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;


@Component
public class SpringCliInitNew implements CommandLineRunner {

    @Value("classpath:system.txt")
    private  org.springframework.core.io.Resource  systemPrompt;

    @Value("${agent.skill.dirs:}")
    private List<org.springframework.core.io.Resource> agentSkillDirs;

    @Resource
    private ChatModel chatModel;

    @Autowired
    private List<Advisor> sessionService;

    @Autowired
    private ToolService toolService;

    @Value("${skill.image.url}")
    private String imageUrl;

    @Value("${skill.image.key}")
    private String imageKey;

    @Value("${skill.image.model}")
    private String imageModel;

    @Autowired
    private ToolCallbackProvider toolCallbackProvider;

    /**
     * 1.ChatClient 构建*
     * 2.defaultSystem
     * 3.defaultAdvisors  sessionService 会话记忆
     * 4. .advisors(SessionAdvisors.session(sessionId)) 胡话id
     * 5.stream
     * 6.工具函数
     *
     */



    @Override
    public void run(String... args) throws Exception {
        System.out.println("欢迎来到dc-cli");

        FileSystemTools fileSystemTools = FileSystemTools.builder().build();
        // 在启动 CLI 时确定保存目录，后续 Shell 即使切换到技能目录也使用同一路径。
        String imageOutputDir = Path.of("output").toAbsolutePath().normalize().toString()
                .replace(File.separatorChar, '/');
        // 让 Shell 请求使用 Spring 解析后的本地配置，命令文本只引用环境变量。
        LocalExecBackend shellBackend = LocalExecBackend.builder().environment(Map.of(
                "SKILL_IMAGE_URL", imageUrl,
                "SKILL_IMAGE_KEY", imageKey,
                "SKILL_IMAGE_MODEL", imageModel,
                "SKILL_IMAGE_OUTPUT_DIR", imageOutputDir)).build();
        ShellTools shellTools = ShellTools.builder().execBackend(shellBackend).build();
        ToolCallback skillTool = SkillsTool.builder().addSkillsResources(agentSkillDirs).build();

        for (var callback : toolCallbackProvider.getToolCallbacks()) {

            var definition = callback.getToolDefinition();

            System.out.println("名称：" + definition.name());
            System.out.println("描述：" + definition.description());
            System.out.println("参数：" + definition.inputSchema());

            System.out.println("--------------------");
        }

        ChatClient client = ChatClient.builder(chatModel)
                .defaultSystem(systemPrompt)
                .defaultAdvisors(sessionService)
                .defaultAdvisors(SimpleLoggerAdvisor.builder().build())
                .defaultTools(toolService)
                .defaultTools(toolCallbackProvider)

                .build();

        String sessionId="session-"+ UUID.randomUUID().toString();
//        String sessionId="session-7230de61-974f-4f7e-b31f-517a495d95fa";

        try (Scanner scanner = new Scanner(System.in)){
            while (true){
                System.out.print("\n> 你:" );
                String userMessage = scanner.nextLine();
//                同步
//                String content = client.prompt().user(userMessage).call().content();
//                流输出
//                Flux<String> content = client.prompt().user(userMessage)
//                        .advisors(SessionAdvisors.session(sessionId))
////                        .tools(toolService, new DesktopFileTool(desktop, scanner, System.out))
//                        .tools(fileSystemTools,shellTools)
//                        .stream()
//                        .content();
                // 每次用户询问，都创建独立的统计对象
                long startTime = System.currentTimeMillis();
                ToolMonitorAdvisor toolMonitor = new ToolMonitorAdvisor();
                AtomicReference<Usage> usageRef = new AtomicReference<>();
                Flux<String> content = client.prompt()
                        .user(userMessage)
                        .advisors(SessionAdvisors.session(sessionId))
                        .advisors(toolMonitor)
                        .tools(fileSystemTools, shellTools,skillTool)
                        .stream()
                        .chatResponse()
                        .doOnNext(response -> {
                            Usage usage = response.getMetadata().getUsage();
                            if (usage != null && usage.getTotalTokens() != null && usage.getTotalTokens() > 0) {
                                usageRef.set(usage);
                            }
                        })
                        .mapNotNull(response -> response.getResult() == null
                                ? null
                                : response.getResult().getOutput().getText());


                System.out.println("\n> AI: ");
                content.doOnNext(System.out::print).blockLast();

                long elapsed = System.currentTimeMillis() - startTime;

                Usage usage = usageRef.get();
                if (usage != null) {
                    System.out.println("\n\n========== Token 统计 ==========");
                    System.out.println("输入 Token：" + usage.getPromptTokens());
                    System.out.println("输出 Token：" + usage.getCompletionTokens());
                    System.out.println("总计 Token：" + usage.getTotalTokens());
                    System.out.println("================================");
                }
                // 工具调用统计
                System.out.println("工具请求次数：" + toolMonitor.getToolCallCount());
                toolMonitor.printSummary();
                System.out.printf("\n总耗时：%.2f 秒%n", elapsed / 1000.0);

                System.out.println("==================================");
            }
        } catch (Exception e) {
            System.out.println(e);
        }

    }
}
