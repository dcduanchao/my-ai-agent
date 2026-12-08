package com.dc.rag.ingestion.splitter;

import com.dc.rag.ingestion.model.IngestionContext;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
public class TokenSplitter implements DocumentSplitter {
    @Override
    public List<Document> split(List<Document> documents, IngestionContext context) {
        return TokenTextSplitter.builder().withChunkSize(context.chunkSize())
                .withChunkOverlap(context.overlap()).withMinChunkSizeChars(0)
                .withMinChunkLengthToEmbed(0).build().apply(documents);
    }
}
