package com.dc.rag.controller;

import com.alibaba.fastjson2.JSONObject;
import com.dc.rag.RagService;
import com.dc.rag.RagSearchQuery;
import java.util.List;
import java.util.Map;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.document.Document;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
@RequestMapping("/api/rag")
public class RagController {

    private final RagService service;

    public RagController(RagService service) {
        this.service = service;
    }

    @PostMapping("/ingest")
    public IngestResult ingest(@RequestBody IngestRequest request) {
        if (request == null || request.documents() == null
                || request.documents().isEmpty() || request.documents().size() > 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "documents 必须包含 1 至 50 条文档");
        }
        List<Document> documents = request.documents().stream().map(input -> {
            if (input == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "document 不能为空");
            }
            return new Document(requireText(input.text(), 20000),
                    input.metadata() == null ? Map.of() : input.metadata());
        }).toList();
        List<Document> chunks = service.ingest(documents);
        return new IngestResult(chunks.size(), chunks.stream().map(DocumentResult::from).toList());
    }

    @PostMapping("/search")
    public List<DocumentResult> search(@RequestBody RagSearchQuery request) {
        return service.search(request).stream().map(DocumentResult::from).toList();
    }

    @PostMapping("/basic")
    public RagResult basic(@RequestBody QueryRequest request) {
        return RagResult.from(service.basic(requireQuery(request)), QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
    }

    @PostMapping("/basic1")
    public RagResult basic1(@RequestBody RagSearchQuery request) {
        return RagResult.from(service.basic1(request), QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
    }

    @PostMapping("/modular")
    public RagResult modular(@RequestBody QueryRequest request) {
        return RagResult.from(service.modular(requireQuery(request)), RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT);
    }

    private static String requireQuery(QueryRequest request) {
        return requireText(request == null ? null : request.query(), 2000);
    }

    private static String requireText(String text, int maxLength) {
        if (text == null || text.isBlank() || text.length() > maxLength) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "文本不能为空且长度不能超过 " + maxLength);
        }
        return text;
    }

    public record DocumentInput(String text, Map<String, Object> metadata) {}
    public record IngestRequest(List<DocumentInput> documents) {}
    public record QueryRequest(String query) {}
    public record IngestResult(int chunkCount, List<DocumentResult> chunks) {}

    public record DocumentResult(String id, String text, Double score, Map<String, Object> metadata) {
        private static DocumentResult from(Document document) {
            return new DocumentResult(document.getId(), document.getText(),
                    document.getScore(), document.getMetadata());
        }
    }

    public record RagResult(String content, List<DocumentResult> documents) {
        private static RagResult from(ChatClientResponse response, String contextKey) {
            ChatResponse chat = response.chatResponse();
            System.out.println(JSONObject.toJSONString(response));
            Generation generation = chat == null ? null : chat.getResult();
            String content = generation == null ? null : generation.getOutput().getText();
            Object value = response.context().get(contextKey);
            List<DocumentResult> documents = value instanceof List<?> list
                    ? list.stream().filter(Document.class::isInstance).map(Document.class::cast)
                            .map(DocumentResult::from).toList()
                    : List.of();
            return new RagResult(content, documents);
        }
    }
}
