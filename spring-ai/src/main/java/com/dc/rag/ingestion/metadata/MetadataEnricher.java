package com.dc.rag.ingestion.metadata;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
public class MetadataEnricher {
    public List<Document> enrich(List<Document> chunks, IngestionContext context) {
        List<Document> result = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            Document chunk = chunks.get(i);
            Map<String, Object> metadata = new HashMap<>(chunk.getMetadata());
            metadata.put("knowledgeId", context.knowledgeId());
            metadata.put("documentId", context.documentId());
            metadata.put("fileName", context.fileName());
            metadata.put("chunkIndex", i);
            String key = context.knowledgeId() + ":" + context.documentId() + ":" + i;
            String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
            result.add(new Document(id, chunk.getText(), metadata));
        }
        return result;
    }
}
