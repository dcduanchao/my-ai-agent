//package com.dc.chatmodel;
//
//import com.alibaba.cloud.ai.graph.agent.ReactAgent;
//import org.springframework.ai.chat.model.ChatModel;
//import org.springframework.beans.factory.annotation.Qualifier;
//import org.springframework.context.annotation.Bean;
//import org.springframework.context.annotation.Configuration;
//import org.springframework.context.annotation.Profile;
//
//@Configuration
//public class AgentConfig {
//
//    @Bean
//    public ReactAgent javaAgent(ChatModel chatModel) {
//
//        return ReactAgent.builder()
//                .name("java_agent")
//                .model(chatModel)
//                .instruction("""
//                        你是一名资深 Java 开发工程师。
//                        擅长 Spring Boot、JVM、Spring AI。
//                        请使用中文回答用户的问题，
//                        并尽可能提供代码示例。
//                        """)
//                .build();
//    }
//
//    @Bean
//    public ReactAgent pyAgent(@Qualifier("openAiChatModel") ChatModel chatModel) {
//
//        return ReactAgent.builder()
//                .name("python_agent")
//                .model(chatModel)
//                .instruction("""
//                        你是一名资深 python_ 开发工程师。
//                        擅长 python_agent。
//                        请使用中文回答用户的问题，
//                        并尽可能提供代码示例。
//                        """)
//                .build();
//    }
//}