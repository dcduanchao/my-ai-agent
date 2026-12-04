package com.dc.config;

import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import org.springframework.ai.mcp.customizer.McpClientCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;

@Configuration
public class HuggingFaceMcpConfig {

    @Bean
    McpClientCustomizer<HttpClientStreamableHttpTransport.Builder> huggingFaceAuthorization(
            @Value("${huggingface.token:}") String token) {
        return (connectionName, transport) -> {
            if ("qwen-image".equals(connectionName) && !token.isBlank()) {
                transport.addHttpRequestCustomizer((request, method, uri, body, context) ->
                        request.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token.strip()));
            }
        };
    }
}
