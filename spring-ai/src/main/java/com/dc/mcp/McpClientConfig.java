package com.dc.mcp;

import org.springframework.ai.mcp.McpToolFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

@Configuration(proxyBeanMethods = false)
@Profile("mcp-client")
public class McpClientConfig {
    @Bean
    public McpToolFilter learningMcpToolFilter() {
        return (connection, tool) -> "multiply".equals(tool.name());
    }
}
