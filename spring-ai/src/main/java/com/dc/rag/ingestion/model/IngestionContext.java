package com.dc.rag.ingestion.model;

public record IngestionContext(String knowledgeId, String documentId, String collection,
                               String fileName, int chunkSize, int overlap) {
    public IngestionContext {
        for (String id : new String[]{knowledgeId, documentId, collection}) {
            if (id == null || !id.matches("[A-Za-z0-9_-]{1,100}"))
                throw new IllegalArgumentException("无效 ID 或 Collection");
        }
        if (fileName == null || fileName.isBlank() || chunkSize < 64 || chunkSize > 2048
                || overlap < 0 || overlap >= chunkSize)
            throw new IllegalArgumentException("文件名或切分参数无效");
    }
}
