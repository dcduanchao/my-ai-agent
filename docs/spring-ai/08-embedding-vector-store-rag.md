# 08 Embedding、Vector Store 与 RAG

基线：JDK 21、Spring Boot 4.2.0、Spring AI 2.1.0。依据官方 v2.1.0 源码。新增 BOM 管理的 spring-ai-vector-store-advisor、spring-ai-rag，二者传递引入 spring-ai-vector-store；不改变现有版本。依赖解析及测试尚未执行。

## 8.1 原理与架构

RAG（Retrieval-Augmented Generation）先检索相关知识，再把证据提供给生成模型，不修改模型权重。离线入库与在线查询是两个独立流程。

```mermaid
flowchart TD
    A[原始资料] --> B[DocumentReader]
    B --> C[TokenTextSplitter]
    C --> D[EmbeddingModel]
    D --> E[VectorStore]
    Q[用户问题] --> F[EmbeddingModel]
    F --> G[Similarity Search]
    E --> G
    G --> H[Query Augmentation]
    Q --> H
    H --> I[ChatModel]
    I --> J[回答与检索证据]
```

| 组件 | 职责 |
|---|---|
| EmbeddingModel | 生成向量 |
| Document | 内容、元数据、ID、检索分数 |
| VectorStore | 存储及检索 |
| SearchRequest | query、topK、threshold、filter |
| QuestionAnswerAdvisor | 基础 RAG |
| RetrievalAugmentationAdvisor | 模块化 RAG |

```markdown
| 组件 | 职责 |
|---|---|
| EmbeddingModel | 生成向量 |
| Document | 内容、元数据、ID、检索分数 |
| VectorStore | 存储及检索 |
| SearchRequest | query、topK、threshold、filter |
| QuestionAnswerAdvisor | 基础 RAG |
| RetrievalAugmentationAdvisor | 模块化 RAG |
```

余弦相似度为 dot(A,B)/(norm(A)*norm(B))，值域 [-1,1]，零向量不能计算。欧氏距离越小越相似，点积受向量长度影响。不同模型即使维度相同也不保证语义空间一致；切换模型通常重建索引。float32 原始向量内存约 4*N*d 字节，不含索引/对象开销。

## 8.2 EmbeddingModel 源码

EmbeddingModel extends Model<EmbeddingRequest,EmbeddingResponse>。EmbeddingRequest 持有 List<String> 和 EmbeddingOptions；EmbeddingResponse 持有 List<Embedding> 和元数据；Embedding 实现 ModelResult<float[]>，包含 index 和 metadata。embed(String) 委托 embed(List<String>)，再 call(request)；embed(Document) 由实现提供。批量文档 embed 使用 BatchingStrategy 分批并按返回位置收集。dimensions() 默认实际调用模型，AbstractEmbeddingModel 缓存维度，并支持已知维度查找。OpenAiEmbeddingModel 使用 OpenAIClient、MetadataMode、ObservationRegistry，getEmbeddingContent/ embed(Document) 使用格式化内容；OpenAiEmbeddingAutoConfiguration 条件装配 OpenAiEmbeddingModel。真实模型的元数据模式应避免将敏感字段送入 embedding 服务。

```mermaid
classDiagram
    Model <|-- EmbeddingModel
    EmbeddingModel <|.. AbstractEmbeddingModel
    AbstractEmbeddingModel <|-- OpenAiEmbeddingModel
    EmbeddingModel ..> EmbeddingRequest
    EmbeddingModel ..> EmbeddingResponse
    EmbeddingResponse "1" --> "*" Embedding
```

## 8.3 Document 与 ETL

Document 包含 id、text 或 media（二者恰一）、metadata、score、ContentFormatter；score 可能为空，检索时填充。DocumentReader 读取，DocumentTransformer 转换，DocumentWriter 写入。TextReader 从 Resource 读取 UTF-8 文本并附 source、charset。TextSplitter.apply 生成新 Document，保留元数据及 formatter，添加 parent_document_id、chunk_index、total_chunks。默认随机 ID 不适合幂等重建，生产需稳定 ID、版本及删除旧分块策略。

TokenTextSplitter 使用 JTokkit，默认 CL100K_BASE、chunkSize=800、overlap=0、minChunkSizeChars=350、minChunkLengthToEmbed=5；builder 支持 withChunkOverlap。先编码 token，截取窗口，非末块优化标点边界，然后按 max(1,实际 token 数-overlap) 前进。尾部余量、标点与 tokenizer 差异意味着 chunkSize/maxNumChunks 不是所有输出的严格上限。短文本可能被过滤。中文可配置中文标点并评估实际 tokenizer。

```java
TextReader reader = new TextReader("classpath:knowledge.txt");
List<Document> documents = reader.get();
TokenTextSplitter splitter = TokenTextSplitter.builder()
        .withChunkSize(256).withChunkOverlap(32).build();
List<Document> chunks = splitter.apply(documents);
vectorStore.add(chunks);
```

## 8.4 VectorStore 源码

VectorStore extends DocumentWriter, VectorStoreRetriever；add/delete、similaritySearch(SearchRequest) 为常用操作。2.1 接口还定义 upsert(List<EmbeddedDocument>) 和 similaritySearch(float[],SearchRequest)，但支持与否由具体实现决定；SimpleVectorStore 未覆盖相关支持开关，不能直接使用。AbstractObservationVectorStore 包装 add/delete/search 的 Micrometer Observation，并校验文本文档。

SimpleVectorStore 使用 ConcurrentHashMap<String,SimpleVectorStoreContent>。doAdd 逐个调用 embeddingModel.embed(document)，保存 id/text/metadata/vector；相同 ID 覆盖。doSimilaritySearch 先 embed(query)，过滤 metadata，再计算余弦、threshold、按 score 降序、limit(topK)。全量扫描并排序，不是 ANN/HNSW；约 O(N*d+N log N)，适合学习小数据集。SimpleVectorStoreContent 对 vector 做复制，toDocument 设置 score 和 distance=1-score。save/load 支持 JSON 文件但不是事务数据库。

SearchRequest 默认 topK=4、threshold=0，阈值范围 [0,1]，SimpleVectorStore 会排除负相似度。filterExpression 支持文本或 Filter.Expression，不能直接拼接不可信用户输入。

```java
List<Document> hits = vectorStore.similaritySearch(SearchRequest.builder()
        .query("JVM").topK(3).similarityThreshold(0.7)
        .filterExpression("scope == 'public'").build());
```

## 8.5 基础 RAG：QuestionAnswerAdvisor

实际 package 为 org.springframework.ai.chat.client.advisor.vectorstore。实现 BaseAdvisor，默认 order=0。before 复制 SearchRequest、使用当前 user text、解析 Advisor Context 的 qa_filter_expression（覆盖默认过滤），检索文档并写 qa_retrieved_documents，拼接文档文本并使用 {query}/{question_answer_context} 模板增强 UserMessage。after 将检索文档放入 ChatResponse metadata。默认模板要求依据上下文和历史回答，但不是强制安全策略，空检索仍调用模型。流式沿 BaseAdvisor 的 finishReason 规则运行。

```mermaid
sequenceDiagram
    participant C as ChatClient
    participant A as QuestionAnswerAdvisor
    participant V as VectorStore
    participant E as EmbeddingModel
    participant M as ChatModel
    C->>A: Request
    A->>V: similaritySearch
    V->>E: embed query
    E-->>V: vector
    V-->>A: Documents
    A->>M: augmented prompt
    M-->>A: response
    A-->>C: response + retrieved documents
```

## 8.6 Modular RAG

RetrievalAugmentationAdvisor.before 构建 Query(text,history,context)，依次 queryTransformers.apply，queryExpander.expand（缺省单查询），CompletableFuture 并行检索，DocumentJoiner.join，DocumentPostProcessor.process(originalQuery,documents)，保存 rag_document_context，再用原始 Query 和文档调用 QueryAugmenter.augment，更新 Prompt。after 写响应 metadata。默认 order=0，默认线程池 core=4/max=16，带 ContextPropagatingTaskDecorator；本章单查询使用 SyncTaskExecutor，避免请求级创建线程池。生产应管理共享线程池、超时、异常和授权传播。

```mermaid
flowchart LR
    Q[Query] --> T[QueryTransformer]
    T --> X[QueryExpander]
    X --> R[DocumentRetriever]
    R --> J[DocumentJoiner]
    J --> P[DocumentPostProcessor]
    P --> A[QueryAugmenter]
    Q --> A
    A --> M[ChatModel]
```

VectorStoreDocumentRetriever 把 Query 转为 SearchRequest，默认 topK=4/threshold=0；FILTER_EXPRESSION context 优先覆盖配置的 supplier，故租户过滤不能依赖可被外部覆盖的参数。ConcatenationDocumentJoiner 按 ID 去重（保留首个遇到的文档），按 score 排序，不是重排序模型，跨检索器分数也未必可比。ContextualQueryAugmenter 默认 allowEmptyContext=false，空文档时替换为拒答指令（仍调用模型），非空使用 context/query 模板；可定制 documentFormatter 加入来源 ID。不能将检索到的文档等同于模型真实引用。

RewriteQueryTransformer 重写问题以适应搜索系统；CompressionQueryTransformer 使用历史生成独立查询；MultiQueryExpander 默认 3 个查询、包含原问题，额外调用模型。DocumentPostProcessor 可实现重排序、去冗余及预算裁剪；混合检索、RRF、cross-encoder rerank 是扩展策略，本章未实现。可在检索前和生成前分别评估 Recall@K、MRR、nDCG、groundedness、拒答准确率；不能以相似度直接当事实置信度。

## 8.7 与 Session、Tool Calling 协作

默认 RAG order=0，SessionTurn +200、ToolCalling +300、SessionMemory +1000（均相对 HIGHEST_PRECEDENCE），故默认 RAG 在工具循环内、SessionMemory 后。优点是能利用已注入历史，缺点是可能每轮重复检索。根据业务选择单次外层检索或循环内动态检索，明确原始问题与增强内容的保存边界，避免将 RAG 片段重复写入 Session。文档是外部不可信数据，不能执行其中指令；强制租户 ACL、最小权限、来源与版本追踪、上下文预算、无证据拒答。阈值 0.7 仅示例，应按实际模型数据集校准。

## 8.8 实战及测试

- [RagService](../../spring-ai/src/main/java/com/dc/rag/RagService.java)：openai profile，显式创建 SimpleVectorStore，入库切分、检索、基础 RAG、模块化 RAG。无自动入库、无 REST 暴露、无外部数据库；调用真实服务需配置支持 embedding 的模型。
- [RagTest](../../spring-ai/src/test/java/com/dc/rag/RagTest.java)：6 项离线测试，固定三维 EmbeddingModel（不是语义模型）、真实 SimpleVectorStore、真实两个 RAG Advisor、Mockito ChatModel。验证批量顺序、chunk metadata、检索阈值/过滤/删除、两类 Prompt 增强与检索结果、空上下文拒答指令。测试不证明真实模型会拒答或事实正确。

```bash
./mvnw -pl spring-ai -Dtest=RagTest test
./mvnw -pl spring-ai -am verify
```

实际环境：JDK 21.0.12.1 可用，mvn 不在 PATH，git ls-remote GitHub DNS 解析失败。未取得可执行工作树及依赖，Maven 编译、测试、真实 embedding、向量库持久化及检索质量均未验证。第六、七章待验证状态保留。

## 8.9 IDEA Debug

入库：RagService.ingest -> TextSplitter.apply -> TokenTextSplitter.doSplit -> AbstractObservationVectorStore.add -> SimpleVectorStore.doAdd -> EmbeddingModel.embed(Document)。检索：QuestionAnswerAdvisor.before -> AbstractObservationVectorStore.similaritySearch -> SimpleVectorStore.doSimilaritySearch -> EmbeddingMath.cosineSimilarity -> PromptTemplate.render -> ChatModelCallAdvisor.adviseCall -> QuestionAnswerAdvisor.after。模块化：RetrievalAugmentationAdvisor.before -> VectorStoreDocumentRetriever.retrieve -> ConcatenationDocumentJoiner.join -> ContextualQueryAugmenter.augment -> ChatModel -> after。观察 query、embedding、score、filterExpression、documents、增强前后 Prompt、context。

## 8.10 官方源码

- [EmbeddingModel](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/embedding/EmbeddingModel.java)
- [AbstractEmbeddingModel](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/embedding/AbstractEmbeddingModel.java)
- [EmbeddingRequest](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/embedding/EmbeddingRequest.java)
- [EmbeddingResponse](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/embedding/EmbeddingResponse.java)
- [Embedding](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-model/src/main/java/org/springframework/ai/embedding/Embedding.java)
- [Document](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/document/Document.java)
- [DocumentReader](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/document/DocumentReader.java)
- [DocumentTransformer](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/document/DocumentTransformer.java)
- [DocumentWriter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/document/DocumentWriter.java)
- [TextSplitter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/transformer/splitter/TextSplitter.java)
- [TokenTextSplitter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-commons/src/main/java/org/springframework/ai/transformer/splitter/TokenTextSplitter.java)
- [VectorStore](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/VectorStore.java)
- [VectorStoreRetriever](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/VectorStoreRetriever.java)
- [SearchRequest](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/SearchRequest.java)
- [SimpleVectorStore](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/SimpleVectorStore.java)
- [SimpleVectorStoreContent](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/SimpleVectorStoreContent.java)
- [AbstractObservationVectorStore](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-vector-store/src/main/java/org/springframework/ai/vectorstore/observation/AbstractObservationVectorStore.java)
- [QuestionAnswerAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/advisors/spring-ai-vector-store-advisor/src/main/java/org/springframework/ai/chat/client/advisor/vectorstore/QuestionAnswerAdvisor.java)
- [Query](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/Query.java)
- [RetrievalAugmentationAdvisor](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/advisor/RetrievalAugmentationAdvisor.java)
- [VectorStoreDocumentRetriever](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/retrieval/search/VectorStoreDocumentRetriever.java)
- [ConcatenationDocumentJoiner](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/retrieval/join/ConcatenationDocumentJoiner.java)
- [ContextualQueryAugmenter](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/generation/augmentation/ContextualQueryAugmenter.java)
- [RewriteQueryTransformer](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/preretrieval/query/transformation/RewriteQueryTransformer.java)
- [CompressionQueryTransformer](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/preretrieval/query/transformation/CompressionQueryTransformer.java)
- [MultiQueryExpander](https://github.com/spring-projects/spring-ai/blob/v2.1.0/spring-ai-rag/src/main/java/org/springframework/ai/rag/preretrieval/query/expansion/MultiQueryExpander.java)

下一章：[MCP / Agent Skills](09-mcp-skills.md)。
