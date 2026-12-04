//package com.dc.config;
//
//@Configuration
//public class SessionConfig {
//
//    /**
//     * 短期会话记忆：JVM 内存
//     */
//    @Bean("shortTermSessionService")
//    @Primary
//    public SessionService shortTermSessionService() {
//        return DefaultSessionService.builder()
//                .sessionRepository(
//                        InMemorySessionRepository.builder()
//                                .build()
//                )
//                .build();
//    }
//
//    /**
//     * 长期会话存储：MySQL
//     */
//    @Bean("longTermSessionService")
//    public SessionService longTermSessionService(
//            SessionRepository sessionRepository) {
//
//        return DefaultSessionService.builder()
//                .sessionRepository(sessionRepository)
//                .build();
//    }
//}