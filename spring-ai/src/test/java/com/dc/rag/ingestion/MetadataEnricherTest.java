package com.dc.rag.ingestion;

import com.dc.rag.ingestion.metadata.MetadataEnricher;
import com.dc.rag.ingestion.model.IngestionContext;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MetadataEnricherTest {
    @Test
    void stableIdsAndMetadata() {
        IngestionContext context = new IngestionContext("kb1", "doc1", "java_docs", "a.txt", 512, 32);
        List<Document> chunks = List.of(new Document("JVM GC", Map.of("page", 1)));
        MetadataEnricher enricher = new MetadataEnricher();
        Document first = enricher.enrich(chunks, context).getFirst();
        Document second = enricher.enrich(chunks, context).getFirst();
        assertEquals(first.getId(), second.getId());
        assertEquals("kb1", first.getMetadata().get("knowledgeId"));
        assertEquals(1, first.getMetadata().get("page"));
        assertEquals(0, first.getMetadata().get("chunkIndex"));
        assertThrows(IllegalArgumentException.class,
                () -> new IngestionContext("kb", "doc", "java_docs", "a.txt", 64, 64));
    }
}
