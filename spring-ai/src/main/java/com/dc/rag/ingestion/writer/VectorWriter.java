package com.dc.rag.ingestion.writer;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class VectorWriter {
    private final VectorStoreRouter router;
    public VectorWriter(VectorStoreRouter router) { this.router = router; }

    public void write(List<Document> chunks, IngestionContext context) {
        VectorStore store = router.get(context.collection());
        for (int i = 0; i < chunks.size(); i += 32) {
            store.add(chunks.subList(i, Math.min(i + 32, chunks.size())));
        }
        // 新分块全部写入后，清除同一文档多余的旧分块。
        store.delete("knowledgeId == '" + context.knowledgeId() + "' && documentId == '"
                + context.documentId() + "' && chunkIndex >= " + chunks.size());
    }
}
