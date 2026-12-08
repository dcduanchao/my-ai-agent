package com.dc.rag.ingestion.splitter;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import java.util.List;

public interface DocumentSplitter {
    List<Document> split(List<Document> documents, IngestionContext context);
}
