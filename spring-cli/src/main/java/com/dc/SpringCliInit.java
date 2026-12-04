//package com.dc;
//
//
//import com.openai.models.conversations.Message;
//import jakarta.annotation.Resource;
//import org.springframework.ai.chat.client.ChatClient;
//import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
//import org.springframework.ai.chat.memory.ChatMemory;
//import org.springframework.ai.chat.model.ChatModel;
//import org.springframework.beans.factory.annotation.Autowired;
//import org.springframework.boot.CommandLineRunner;
//import org.springframework.stereotype.Component;
//import reactor.core.publisher.Flux;
//
//import java.util.Scanner;
//
////新版本内存记忆已废弃改成spring-session
////@Component
//public class SpringCliInit implements CommandLineRunner {
//
//    @Resource
//    private ChatModel chatModel;
//
//    //2.1.0 废弃  3.0.0完全溢出
//    @Autowired
//    private ChatMemory chatMemory;
//
//    @Override
//    public void run(String... args) throws Exception {
//        System.out.println("欢迎来到dc-cli");
//        ChatClient client = ChatClient.builder(chatModel).defaultAdvisors(MessageChatMemoryAdvisor.builder(chatMemory).build()).build();
////        ChatClient client = ChatClient.builder(chatModel).build();
//        try (Scanner scanner = new Scanner(System.in)){
//            while (true){
//                System.out.print("\n> 你:" );
//                String userMessage = scanner.nextLine();
////                同步
////                String content = client.prompt().user(userMessage).call().content();
////                流输出
//                Flux<String> content = client.prompt().user(userMessage).advisors(a->a.param(ChatMemory.CONVERSATION_ID,"1111111")).stream().content();
//                System.out.println("\n> AI: ");
//                content.doOnNext(System.out::print).blockLast();
//
//            }
//        } catch (Exception e) {
//            System.out.println(e);
//        }
//
//    }
//}
