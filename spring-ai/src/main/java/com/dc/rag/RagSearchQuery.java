package com.dc.rag;

public record RagSearchQuery(String query, Integer topK, Double similarityThreshold,
                             String knowledgeId, String documentId) {

    public RagSearchQuery {
        if (query == null || query.isBlank() || query.length() > 2000) {
            throw new IllegalArgumentException("query 不能为空且长度不能超过 2000");
        }
        topK = topK == null ? 3 : topK;
        similarityThreshold = similarityThreshold == null ? 0.7 : similarityThreshold;
        if (topK < 1 || topK > 100) {
            throw new IllegalArgumentException("topK 必须在 1 至 100 之间");
        }
        if (!Double.isFinite(similarityThreshold) || similarityThreshold < 0 || similarityThreshold > 1) {
            throw new IllegalArgumentException("similarityThreshold 必须在 0 至 1 之间");
        }
        if ((knowledgeId != null && knowledgeId.isBlank()) || (documentId != null && documentId.isBlank())) {
            throw new IllegalArgumentException("knowledgeId 和 documentId 填写时不能为空白");
        }
    }
}
