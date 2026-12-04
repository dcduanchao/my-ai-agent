package com.dc.rag;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import static org.junit.jupiter.api.Assertions.*;

// 仅显式开启时访问本地 Ollama，不调用 ChatModel 或收费 API。
@EnabledIfEnvironmentVariable(named = "RUN_OLLAMA_EMBEDDING_TEST", matches = "true")
class OllamaEmbeddingTest {

    @Test
    void embedsAndRetrievesWithRealLocalModel() {
        String baseUrl = System.getenv().getOrDefault("OLLAMA_BASE_URL", "http://localhost:11434");
        String modelName = System.getenv().getOrDefault("OLLAMA_EMBEDDING_MODEL", "qwen3-embedding:0.6b");
        OllamaEmbeddingModel model = OllamaEmbeddingModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(baseUrl).build())
                .options(OllamaEmbeddingOptions.builder().model(modelName).truncate(false).build())
                .build();

        String javaText = "JVM 垃圾回收负责回收不可达对象，释放堆内存。";
        String weatherText = "天气预报介绍降雨、气温和风速。";
        List<float[]> vectors = model.embed(List.of(javaText, weatherText));
        assertEquals(2, vectors.size());
        int dimensions = vectors.getFirst().length;
        assertTrue(dimensions > 0);
        assertEquals(dimensions, vectors.getLast().length);
        if ("qwen3-embedding:0.6b".equals(modelName)) {
            assertEquals(1024, dimensions);
        }
        for (float[] vector : vectors) {
            for (float value : vector) {
                assertTrue(Float.isFinite(value));
            }
        }

        SimpleVectorStore store = SimpleVectorStore.builder(model).build();
        store.add(List.of(new Document(javaText), new Document(weatherText)));
        // 不把未经校准的 0.7 阈值作为真实模型测试的通过标准。
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query(javaText).topK(1).similarityThreshold(0.0).build());
        assertEquals(1, hits.size());
        assertEquals(javaText, hits.getFirst().getText());
    }
}
