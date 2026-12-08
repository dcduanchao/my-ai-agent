package com.dc.rag.ingestion.reader;

import org.springframework.ai.document.DocumentReader;
import org.springframework.ai.reader.TextReader;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.tika.TikaDocumentReader;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import java.util.Locale;

@Component
public class ReaderFactory {
    public DocumentReader create(Resource resource, String fileName) {
        return switch (fileName.substring(fileName.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)) {
            case "txt", "md", "markdown" -> new TextReader(resource);
            case "pdf" -> new PagePdfDocumentReader(resource);
            case "doc", "docx", "ppt", "pptx", "html" -> new TikaDocumentReader(resource);
            default -> throw new IllegalArgumentException("不支持的文件类型");
        };
    }
}
