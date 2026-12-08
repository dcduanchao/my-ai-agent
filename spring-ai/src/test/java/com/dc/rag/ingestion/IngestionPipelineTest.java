package com.dc.rag.ingestion;

import com.dc.rag.ingestion.model.*;
import com.dc.rag.ingestion.pipeline.IngestionPipeline;
import com.dc.rag.ingestion.reader.ReaderFactory;
import com.dc.rag.ingestion.processor.TextCleanProcessor;
import com.dc.rag.ingestion.splitter.TokenSplitter;
import com.dc.rag.ingestion.metadata.MetadataEnricher;
import com.dc.rag.ingestion.writer.VectorWriter;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class IngestionPipelineTest {
    @Test
    void textFileFlowsThroughPipeline() {
        VectorWriter writer = mock(VectorWriter.class);
        IngestionPipeline pipeline = new IngestionPipeline(new ReaderFactory(), List.of(new TextCleanProcessor()),
                new TokenSplitter(), new MetadataEnricher(), writer);
        IngestionContext context = new IngestionContext("kb", "doc", "java_docs", "demo.txt", 64, 8);
        ByteArrayResource resource = new ByteArrayResource("JVM garbage collection. ".repeat(100)
                .getBytes(StandardCharsets.UTF_8)) {
            @Override public String getFilename() { return "demo.txt"; }
        };
        List<IngestionStatus> stages = new ArrayList<IngestionStatus>();
        assertTrue(pipeline.execute(resource, context, stages::add) > 1);
        assertEquals(List.of(IngestionStatus.PARSING, IngestionStatus.PROCESSING,
                IngestionStatus.SPLITTING, IngestionStatus.INDEXING), stages);
        verify(writer).write(anyList(), eq(context));
    }
}
