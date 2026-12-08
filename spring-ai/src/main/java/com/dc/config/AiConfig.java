package com.dc.config;


import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AiConfig {

    @Bean
    public EmbeddingOptions embeddingOptions(){

        return EmbeddingOptions.builder().dimensions(1024)
                .build();
    }
}
