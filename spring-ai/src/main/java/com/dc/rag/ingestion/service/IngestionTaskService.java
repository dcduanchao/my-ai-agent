package com.dc.rag.ingestion.service;

import com.dc.rag.ingestion.model.*;
import com.dc.rag.ingestion.pipeline.IngestionPipeline;
import com.dc.rag.ingestion.writer.VectorStoreRouter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executor;

@Service
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class IngestionTaskService {
    private static final Logger log = LoggerFactory.getLogger(IngestionTaskService.class);
    private final IngestionPipeline pipeline;
    private final VectorStoreRouter router;
    private final Executor executor;
    private final Map<UUID, IngestionResult> tasks = new HashMap<>();
    private final Set<String> running = new HashSet<>();

    public IngestionTaskService(IngestionPipeline pipeline, VectorStoreRouter router,
                                @Qualifier("ingestionExecutor") Executor executor) {
        this.pipeline = pipeline;
        this.router = router;
        this.executor = executor;
    }

    public synchronized IngestionResult get(UUID id) { return tasks.get(id); }

    private synchronized void update(UUID id, IngestionStatus status, int count, String error) {
        tasks.put(id, new IngestionResult(id, status, count, error, Instant.now()));
    }

    public synchronized UUID submit(byte[] bytes, IngestionContext context) {
        router.get(context.collection());
        tasks.entrySet().removeIf(e -> terminal(e.getValue())
                && e.getValue().updatedAt().isBefore(Instant.now().minusSeconds(3600)));
        if (tasks.size() >= 1000) throw new IllegalStateException("任务容量已满");
        String key = context.collection() + ":" + context.knowledgeId() + ":" + context.documentId();
        if (!running.add(key)) throw new IllegalStateException("文档正在入库");
        UUID id = UUID.randomUUID();
        update(id, IngestionStatus.PENDING, 0, null);
        try {
            executor.execute(() -> {
                try {
                    ByteArrayResource resource = new ByteArrayResource(bytes) {
                        @Override public String getFilename() { return context.fileName(); }
                    };
                    int count = pipeline.execute(resource, context, stage -> update(id, stage, 0, null));
                    update(id, IngestionStatus.SUCCESS, count, null);
                } catch (Exception e) {
                    log.warn("入库失败: {}", id, e);
                    update(id, IngestionStatus.FAILED, 0, "入库失败，请查看服务日志");
                } finally {
                    synchronized (this) { running.remove(key); }
                }
            });
        } catch (RuntimeException e) {
            tasks.remove(id);
            running.remove(key);
            throw e;
        }
        return id;
    }

    private static boolean terminal(IngestionResult result) {
        return result.status() == IngestionStatus.SUCCESS || result.status() == IngestionStatus.FAILED;
    }
}
