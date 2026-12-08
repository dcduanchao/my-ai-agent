package com.dc.rag.ingestion.pipeline;

import com.dc.rag.ingestion.model.*;
import com.dc.rag.ingestion.reader.ReaderFactory;
import com.dc.rag.ingestion.processor.DocumentProcessor;
import com.dc.rag.ingestion.splitter.DocumentSplitter;
import com.dc.rag.ingestion.metadata.MetadataEnricher;
import com.dc.rag.ingestion.writer.VectorWriter;
import org.springframework.ai.document.Document;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.function.Consumer;

@Service
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class IngestionPipeline {
    private final ReaderFactory readers;
    private final List<DocumentProcessor> processors;
    private final DocumentSplitter splitter;
    private final MetadataEnricher enricher;
    private final VectorWriter writer;

    public IngestionPipeline(ReaderFactory readers, List<DocumentProcessor> processors,
                             DocumentSplitter splitter, MetadataEnricher enricher, VectorWriter writer) {
        this.readers = readers;
        this.processors = processors;
        this.splitter = splitter;
        this.enricher = enricher;
        this.writer = writer;
    }

    public int execute(Resource resource, IngestionContext context, Consumer<IngestionStatus> stage) {
        stage.accept(IngestionStatus.PARSING);
        List<Document> documents = readers.create(resource, context.fileName()).get();
        stage.accept(IngestionStatus.PROCESSING);
        for (DocumentProcessor processor : processors) {
            documents = processor.process(documents, context);
        }
        stage.accept(IngestionStatus.SPLITTING);
        List<Document> chunks = enricher.enrich(splitter.split(documents, context), context);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("没有可入库文本");
        }
        stage.accept(IngestionStatus.INDEXING);
        writer.write(chunks, context);
        return chunks.size();
    }
}
