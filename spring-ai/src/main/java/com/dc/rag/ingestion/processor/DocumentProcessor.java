package com.dc.rag.ingestion.processor;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import java.util.List;

public interface DocumentProcessor {
    List<Document> process(List<Document> documents, IngestionContext context);
}
