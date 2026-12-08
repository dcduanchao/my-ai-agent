package com.dc.rag.ingestion.controller;

import com.dc.rag.ingestion.model.*;
import com.dc.rag.ingestion.service.IngestionTaskService;
import com.dc.rag.ingestion.writer.VectorStoreRouter;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;

@RestController
@RequestMapping("/api/rag/ingestion")
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class IngestionController {
    private final IngestionTaskService tasks;
    private final VectorStoreRouter router;
    public IngestionController(IngestionTaskService tasks, VectorStoreRouter router) {
        this.tasks = tasks;
        this.router = router;
    }

    @PostMapping("/documents")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Map<String, UUID> upload(@RequestParam("file") MultipartFile file,
                                    @RequestParam("knowledgeId") String knowledgeId,
                                    @RequestParam("documentId") String documentId,
                                    @RequestParam("collection") String collection,
                                    @RequestParam(value = "chunkSize", defaultValue = "512") int chunkSize,
                                    @RequestParam(value = "overlap", defaultValue = "32") int overlap)
            throws IOException {
        if (file.isEmpty() || file.getSize() > 10 * 1024 * 1024)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文件必须为 1 字节至 10 MB");
        try {
            String name = Objects.requireNonNullElse(file.getOriginalFilename(), "unknown").replace('\\', '/');
            name = name.substring(name.lastIndexOf('/') + 1);
            IngestionContext context = new IngestionContext(knowledgeId, documentId, collection, name, chunkSize, overlap);
            return Map.of("taskId", tasks.submit(file.getBytes(), context));
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IllegalStateException | RejectedExecutionException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "入库任务繁忙");
        }
    }

    @GetMapping("/tasks/{id}")
    public IngestionResult task(@PathVariable("id") UUID id) {
        IngestionResult result = tasks.get(id);
        if (result == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return result;
    }

    @PostMapping("/search")
    public List<Document> search(@RequestBody SearchInput input) {
        if (input == null || input.knowledgeId() == null
                || !input.knowledgeId().matches("[A-Za-z0-9_-]{1,100}")
                || input.query() == null || input.query().isBlank() || input.query().length() > 2000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "检索参数不合法");
        try {
            return router.get(input.collection()).similaritySearch(SearchRequest.builder()
                    .query(input.query()).topK(5)
                    .filterExpression("knowledgeId == '" + input.knowledgeId() + "'").build());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    public record SearchInput(String collection, String knowledgeId, String query) {}
}
