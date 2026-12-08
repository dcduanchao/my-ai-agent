package com.dc.rag.ingestion.writer;

import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.Map;

@Component
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class VectorStoreRouter {
    private final Map<String, VectorStore> stores;

    public VectorStoreRouter(@Qualifier("javaVectorStore") VectorStore javaStore,
                             @Qualifier("productVectorStore") VectorStore productStore,
                             @Qualifier("companyVectorStore") VectorStore companyStore,
                             @Value("${app.qdrant.collection.java}") String javaName,
                             @Value("${app.qdrant.collection.product}") String productName,
                             @Value("${app.qdrant.collection.company}") String companyName) {
        stores = Map.of(javaName, javaStore, productName, productStore, companyName, companyStore);
    }

    public VectorStore get(String collection) {
        if (collection == null || !stores.containsKey(collection))
            throw new IllegalArgumentException("未知 Collection");
        return stores.get(collection);
    }
}
