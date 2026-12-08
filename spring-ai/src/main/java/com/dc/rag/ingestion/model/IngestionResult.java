package com.dc.rag.ingestion.model;

import java.time.Instant;
import java.util.UUID;

public record IngestionResult(UUID taskId, IngestionStatus status, int chunkCount,
                              String error, Instant updatedAt) {}
