package com.dc.config;

import org.springframework.ai.model.ollama.autoconfigure.OllamaEmbeddingProperties;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(OllamaEmbeddingProperties.class)
@ConditionalOnProperty(
        name = "spring.ai.model.embedding",
        havingValue = "ollama")
public class EmbeddingConfig {

    @Bean
    public OllamaEmbeddingOptions ollamaEmbeddingOptions(
            OllamaEmbeddingProperties properties,
            @Value("${app.embedding.dimensions:1024}")
            int dimensions) {

        return OllamaEmbeddingOptions.builder()
                .model(properties.getModel())
                .truncate(properties.getTruncate())
                .keepAlive(properties.getKeepAlive())
                .dimensions(dimensions)
                .build();
    }

    @Bean
    @Primary
    public OllamaEmbeddingModel ollamaEmbeddingModel(
            OllamaApi ollamaApi,
            OllamaEmbeddingOptions options) {

        return OllamaEmbeddingModel.builder()
                .ollamaApi(ollamaApi)
                .options(options)
                .build();
    }
}