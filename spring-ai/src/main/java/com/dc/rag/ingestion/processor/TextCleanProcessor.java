package com.dc.rag.ingestion.processor;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
public class TextCleanProcessor implements DocumentProcessor {
    @Override
    public List<Document> process(List<Document> documents, IngestionContext context) {
        return documents.stream().filter(d -> d.getText() != null && !d.getText().isBlank())
                .map(d -> new Document(d.getId(), d.getText().replace("\r\n", "\n").strip(),
                        d.getMetadata())).toList();
    }
}
