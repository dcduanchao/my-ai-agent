package com.dc.config;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

@Configuration
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class QdrantConfig {

    @Bean
    public QdrantClient qdrantClient(
            @Value("${spring.ai.vectorstore.qdrant.host}") String host,
            @Value("${spring.ai.vectorstore.qdrant.port:6334}") int port,
            @Value("${spring.ai.vectorstore.qdrant.use-tls:false}") boolean tls) {

        return new QdrantClient(
                QdrantGrpcClient.newBuilder(host, port, tls)
                        .build()
        );
    }

    @Primary
    @Bean("javaVectorStore")
    public VectorStore javaVectorStore(
            QdrantClient qdrantClient,
            EmbeddingModel embeddingModel,
            @Value("${app.qdrant.collection.java}") String collection) {

        return QdrantVectorStore.builder(qdrantClient, embeddingModel)
                .collectionName(collection)
                .initializeSchema(true)
                .batchingStrategy(new TokenCountBatchingStrategy())
                .build();
    }

    @Bean("productVectorStore")
    public VectorStore productVectorStore(
            QdrantClient qdrantClient,
            EmbeddingModel embeddingModel,
            @Value("${app.qdrant.collection.product}") String collection) {

        return QdrantVectorStore.builder(qdrantClient, embeddingModel)
                .collectionName(collection)
                .initializeSchema(true)
                .build();
    }

    @Bean("companyVectorStore")
    public VectorStore companyVectorStore(
            QdrantClient qdrantClient,
            EmbeddingModel embeddingModel,
            @Value("${app.qdrant.collection.company}") String collection) {

        return QdrantVectorStore.builder(qdrantClient, embeddingModel)
                .collectionName(collection)
                .initializeSchema(true)
                .build();
    }
}