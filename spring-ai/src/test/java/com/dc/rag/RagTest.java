package com.dc.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class RagTest {
    private static final String JVM = "JVM garbage collection reclaims unreachable objects.";
    private static final String WEATHER = "Weather forecasts describe rain and temperature.";

    @Test
    void embeddingBatchPreservesInputOrder() {
        EmbeddingModel model = new FixtureEmbeddingModel();
        List<float[]> vectors = model.embed(List.of(JVM, WEATHER));
        assertArrayEquals(new float[]{1, 0, 0}, vectors.get(0));
        assertArrayEquals(new float[]{0, 1, 0}, vectors.get(1));
        assertEquals(3, model.dimensions());
    }

    @Test
    void splitterPreservesSourceAndChunkMetadata() {
        Document parent = new Document("parent", "JVM memory and garbage collection. ".repeat(40),
                Map.of("source", "jvm.txt"));
        List<Document> chunks = TokenTextSplitter.builder().withChunkSize(20)
                .withChunkOverlap(4).withMinChunkSizeChars(0)
                .withMinChunkLengthToEmbed(0).build().split(parent);
        assertTrue(chunks.size() > 1);
        for (int i = 0; i < chunks.size(); i++) {
            assertEquals("parent", chunks.get(i).getMetadata().get("parent_document_id"));
            assertEquals("jvm.txt", chunks.get(i).getMetadata().get("source"));
            assertEquals(i, chunks.get(i).getMetadata().get("chunk_index"));
        }
    }

    @Test
    void similarityThresholdTopKAndFilter() {
        SimpleVectorStore store = SimpleVectorStore.builder(new FixtureEmbeddingModel()).build();
        store.add(List.of(new Document("jvm", JVM, Map.of("scope", "public")),
                new Document("weather", WEATHER, Map.of("scope", "public")),
                new Document("private", "JVM private notes", Map.of("scope", "private"))));
        List<Document> results = store.similaritySearch(SearchRequest.builder().query("JVM")
                .topK(1).similarityThreshold(0.8).filterExpression("scope == 'public'").build());
        assertEquals(List.of("jvm"), results.stream().map(Document::getId).toList());
        assertEquals(1.0, results.getFirst().getScore(), 0.00001);
        store.delete(List.of("jvm"));
        assertTrue(store.similaritySearch(SearchRequest.builder().query("JVM")
                .similarityThreshold(0.8).filterExpression("scope == 'public'").build()).isEmpty());
    }

    @Test
    void serviceSearchCombinesMetadataWithThresholdAndTopK() {
        EmbeddingModel embedding = new FixtureEmbeddingModel();
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        RagService service = new RagService(ChatClient.builder(chatModel()), embedding, store);
        store.add(List.of(new Document("match", JVM, Map.of("knowledgeId", "java", "documentId", "gc")),
                new Document("otherDoc", JVM, Map.of("knowledgeId", "java", "documentId", "memory")),
                new Document("otherKb", JVM, Map.of("knowledgeId", "notes", "documentId", "gc")),
                new Document("lowScore", WEATHER, Map.of("knowledgeId", "java", "documentId", "gc"))));

        List<Document> matches = service.search(new RagSearchQuery("JVM", null, null, "java", "gc"));
        assertEquals(List.of("match"), matches.stream().map(Document::getId).toList());
        assertEquals(2, service.search(new RagSearchQuery("JVM", null, 0.0, "java", "gc")).size());
        assertEquals(2, service.search(new RagSearchQuery("JVM", null, null, null, "gc")).size());
        assertEquals(2, service.search(new RagSearchQuery("JVM", null, null, "java", null)).size());
        assertEquals(1, service.search(new RagSearchQuery("JVM", 1, null, "java", null)).size());
        assertEquals(3, service.search("JVM").size());
    }

    @Test
    void basicRagInjectsOnlyRetrievedKnowledge() {
        ChatModel model = chatModel();
        RagService service = service(model);
        ChatClientResponse response = service.basic("JVM?");
        assertPrompt(model, JVM, WEATHER);
        assertTrue(response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS) instanceof List<?> docs
                && docs.size() == 1);
    }

    @Test
    void basic1UsesSearchConditionsForPromptAndRetrievedDocuments() {
        ChatModel model = chatModel();
        EmbeddingModel embedding = new FixtureEmbeddingModel();
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        RagService service = new RagService(ChatClient.builder(model), embedding, store);
        store.add(List.of(new Document("selected", WEATHER, Map.of("knowledgeId", "java", "documentId", "gc")),
                new Document("otherDoc", JVM, Map.of("knowledgeId", "java", "documentId", "memory")),
                new Document("otherKb", JVM, Map.of("knowledgeId", "notes", "documentId", "gc"))));

        // 匹配两个 ID 的分块与问题的相似度为 0，显式降低阈值后才会进入提示词。
        RagSearchQuery query = new RagSearchQuery("JVM?", 2, 0.0, "java", "gc");
        ChatClientResponse response = service.basic1(query);

        assertPrompt(model, WEATHER, JVM);
        Object retrieved = response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS);
        assertTrue(retrieved instanceof List<?> docs && docs.size() == 1
                && docs.getFirst() instanceof Document document && document.getId().equals("selected"));
    }

    @Test
    void modularRagInjectsKnowledgeAndReturnsDocuments() {
        ChatModel model = chatModel();
        RagService service = service(model);
        ChatClientResponse response = service.modular("JVM?");
        assertPrompt(model, JVM, WEATHER);
        assertTrue(response.context().get(RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT) instanceof List<?> docs
                && docs.size() == 1);
    }

    @Test
    void emptyContextUsesRefusalInstructionNotInventedKnowledge() {
        ChatModel model = chatModel();
        RagService service = service(model);
        ChatClientResponse response = service.modular("unrelated topic");
        assertPrompt(model, "outside your knowledge base", JVM);
        assertEquals(List.of(), response.context().get(RetrievalAugmentationAdvisor.DOCUMENT_CONTEXT));
    }

    private static ChatModel chatModel() {
        ChatModel model = mock(ChatModel.class);
        when(model.getOptions()).thenReturn(ChatOptions.builder().model("mock").build());
        when(model.call(any(Prompt.class))).thenReturn(
                new ChatResponse(List.of(new Generation(new AssistantMessage("fixture answer")))));
        return model;
    }

    private static RagService service(ChatModel model) {
        EmbeddingModel embedding = new FixtureEmbeddingModel();
        RagService service = new RagService(ChatClient.builder(model), embedding,
                SimpleVectorStore.builder(embedding).build());
        service.ingest(List.of(new Document(JVM), new Document(WEATHER)));
        return service;
    }

    private static void assertPrompt(ChatModel model, String included, String excluded) {
        ArgumentCaptor<Prompt> captor = ArgumentCaptor.forClass(Prompt.class);
        verify(model).call(captor.capture());
        String text = captor.getValue().getUserMessage().getText();
        assertNotNull(text);
        assertTrue(text.contains(included));
        assertFalse(text.contains(excluded));
    }

    // 固定三维向量仅用于确定性测试，不代表真实语义模型。
    private static final class FixtureEmbeddingModel implements EmbeddingModel {
        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<Embedding> result = new ArrayList<>();
            List<String> inputs = request.getInstructions();
            for (int i = 0; i < inputs.size(); i++) {
                result.add(new Embedding(vector(inputs.get(i)), i));
            }
            return new EmbeddingResponse(result);
        }

        @Override
        public float[] embed(Document document) {
            return embed(document.getText());
        }

        @Override
        public int dimensions() {
            return 3;
        }

        private static float[] vector(String text) {
            String lower = text.toLowerCase(Locale.ROOT);
            if (lower.contains("jvm")) {
                return new float[]{1, 0, 0};
            }
            if (lower.contains("weather")) {
                return new float[]{0, 1, 0};
            }
            return new float[]{0, 0, 1};
        }
    }
}
