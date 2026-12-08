package com.dc.rag;

import java.util.List;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.generation.augmentation.ContextualQueryAugmenter;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "spring.ai.model.embedding", havingValue = "ollama")
public class RagService {
    //本地
    private final VectorStore store;
    private final ChatClient client;
//    public RagService(ChatClient.Builder builder,@Qualifier("ollamaEmbeddingModel") EmbeddingModel embeddingModel) {
//        this.store = SimpleVectorStore.builder(embeddingModel).build();
//        this.client = builder.build();
//    }

        public RagService(ChatClient.Builder builder,
                          @Qualifier("ollamaEmbeddingModel") EmbeddingModel embeddingModel
                , @Qualifier("javaVectorStore")  VectorStore vectorStore) {
        this.store = vectorStore;
        this.client = builder.build();
    }

    public List<Document> ingest(List<Document> documents) {
        List<Document> chunks = TokenTextSplitter.builder()
                .withChunkSize(256).withChunkOverlap(32)
                .withMinChunkSizeChars(40).build().apply(documents);
        if (!chunks.isEmpty()) {
            store.add(chunks);
        }
        return chunks;
    }

    public List<Document> search(String query) {
        return search(new RagSearchQuery(query, null, null, null, null));
    }

    public List<Document> search(RagSearchQuery query) {
        return store.similaritySearch(buildSearchRequest(query));
    }

    private static SearchRequest buildSearchRequest(RagSearchQuery query) {
        SearchRequest.Builder request = SearchRequest.builder().query(query.query())
                .topK(query.topK()).similarityThreshold(query.similarityThreshold());
        FilterExpressionBuilder filters = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op filter = null;
        if (query.knowledgeId() != null) {
            filter = filters.eq("knowledgeId", query.knowledgeId());
        }
        if (query.documentId() != null) {
            FilterExpressionBuilder.Op document = filters.eq("documentId", query.documentId());
            filter = filter == null ? document : filters.and(filter, document);
        }
        if (filter != null) {
            request.filterExpression(filter.build());
        }
        return request.build();
    }

    public ChatClientResponse basic(String question) {
        return client.prompt().user(question).advisors(
                QuestionAnswerAdvisor.builder(store)
                .searchRequest(SearchRequest.builder().topK(3).similarityThreshold(0.7).build())
                .build())
                .call().chatClientResponse();
    }

    public ChatClientResponse basic1(RagSearchQuery query) {
        QuestionAnswerAdvisor advisor = QuestionAnswerAdvisor.builder(store)
                .searchRequest(buildSearchRequest(query))
                .build();
        return client.prompt().user(query.query()).advisors(advisor).call().chatClientResponse();
    }

    public ChatClientResponse modular(String question) {
        // 单查询学习示例使用同步 executor，避免为每次请求创建线程池。
        return client.prompt().user(question).advisors(
                RetrievalAugmentationAdvisor.builder()
                .documentRetriever(VectorStoreDocumentRetriever.builder().vectorStore(store)
                        .topK(3)
                        .similarityThreshold(0.7)
                        .build())
                .queryAugmenter(ContextualQueryAugmenter.builder().allowEmptyContext(false).build())
                .taskExecutor(new SyncTaskExecutor())
                        .build()).call().chatClientResponse();
    }
}
