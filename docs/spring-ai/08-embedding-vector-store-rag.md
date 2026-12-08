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

- 选择 Ollama embedding 时，RagService 使用注入的 `javaVectorStore`（Qdrant）完成入库、检索和问答。[RagService](../../spring-ai/src/main/java/com/dc/rag/RagService.java)
- 离线测试使用固定三维向量、SimpleVectorStore 和 Mockito ChatModel，覆盖分块、元数据组合筛选、阈值、条数限制、删除和两种 RAG Advisor 的提示词增强。[RagTest](../../spring-ai/src/test/java/com/dc/rag/RagTest.java)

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

## 8.11 Ollama + Qwen3-Embedding 本地部署

应用启动时默认激活 `openai` 和 `ollama-embedding` 两个 profile。OpenAI 提供 ChatModel，Ollama 提供 EmbeddingModel。仅激活 `openai` 时，基础配置的 `spring.ai.model.embedding=none` 生效。RagService 仅在选择 Ollama embedding 时注册。

```mermaid
flowchart LR
    D[Document / Query] --> E[OllamaEmbeddingModel]
    E --> O[Ollama /api/embed]
    O --> Q[Qwen3-Embedding]
    Q --> V[SimpleVectorStore]
    V --> R[RAG Advisor]
    R --> C[OpenAiChatModel]
```

安装：https://ollama.com/download 。Linux 可使用官方安装说明；桌面系统启动 Ollama 应用后无需重复 serve。模型列表：https://ollama.com/library/qwen3-embedding 。

| Tag | 下载大小约 | 原始输出维度 |
|---|---:|---:|
| qwen3-embedding:0.6b | 639 MB | 1024 |
| qwen3-embedding:4b | 2.5 GB | 2560 |
| qwen3-embedding:8b | 4.7 GB | 4096 |

```markdown
| Tag | 下载大小约 | 原始输出维度 |
|---|---:|---:|
| qwen3-embedding:0.6b | 639 MB | 1024 |
| qwen3-embedding:4b | 2.5 GB | 2560 |
| qwen3-embedding:8b | 4.7 GB | 4096 |
```

下载大小与实际 RAM/VRAM 占用不同。以下示例使用 0.6b，运行应用时可通过 `OLLAMA_EMBEDDING_MODEL=qwen3-embedding:0.6b` 指定相同的模型标签。[模型卡](https://huggingface.co/Qwen/Qwen3-Embedding-0.6B)

```bash
# 在服务尚未运行时另开终端执行 ollama serve
ollama pull qwen3-embedding:0.6b
ollama list
curl http://localhost:11434/api/embed -H 'Content-Type: application/json' \
  -d '{"model":"qwen3-embedding:0.6b","input":["JVM 垃圾回收","天气预报"],"truncate":false}'
```

API 返回 embeddings 二维数组，可用 jq '.embeddings | map(length)' 检查维度。接口为 /api/embed 而不是旧 /api/embeddings。官方 API：https://docs.ollama.com/api/embed 。远端部署需配置 OLLAMA_BASE_URL，服务端仅在可信网络中开放端口，避免将默认无鉴权接口暴露公网。

### Spring AI 配置与源码

配置文件 [application-ollama-embedding.properties](../../spring-ai/src/main/resources/application-ollama-embedding.properties) 使用 2.1 扁平属性 spring.ai.ollama.embedding.model，而非废弃的 options.model。明确 spring.ai.model.chat=openai 和 spring.ai.model.embedding=ollama，防止多个 provider 默认装配冲突。truncate=false 让过长输入报错；keep-alive=5m；手动 pull，启动不自动下载。通过 OLLAMA_EMBEDDING_MODEL 更换模型，未指定 dimensions 时使用模型默认维度。2.1.0 OllamaEmbeddingOptions 有 dimensions 方法，但 OllamaEmbeddingProperties.toOptions 未绑定该字段，不虚构配置项。

```bash
./mvnw -pl spring-ai spring-boot:run
```

OpenAI Key 仍按已有本地配置提供。仅向量化和检索在本地，RAG 增强后的文本会发给现有 ChatModel，不能宣称全链路离线。

OllamaEmbeddingAutoConfiguration 通过 ConditionalOnProperty 选择 ollama，OllamaEmbeddingProperties.toOptions -> OllamaEmbeddingModel.builder -> call(EmbeddingRequest) 合并 options -> OllamaApi.EmbeddingsRequest -> OllamaApi.embed POST /api/embed -> EmbeddingResponse。embed(Document) 直接使用 getText，不像 OpenAiEmbeddingModel 使用格式化元数据。Observation 会记录模型调用，dimensions 可能触发探测请求。

Qwen 模型卡推荐检索 query 使用任务指令（Instruct: Given a technical question, retrieve relevant passages that answer the question. 换行 Query: 原始问题），文档保持原文。基础示例不自动加入指令；进阶可在检索层统一加前缀，避免修改最终生成的原始问题，并使用真实数据评估。CL100K_BASE 切分不是 Qwen tokenizer；truncate=false 有助于暴露长度错误。更换模型/维度/预处理后重新入库，禁止混合不同向量空间。阈值 0.7 是旧教学默认，真实模型需校准。

### 真实本地测试

[OllamaEmbeddingTest](../../spring-ai/src/test/java/com/dc/rag/OllamaEmbeddingTest.java) 默认跳过，显式开启后仅调用 Ollama，验证批量向量、维度、有限数值与真实 SimpleVectorStore 自匹配检索，不调用 ChatModel。自匹配仅为连通性测试，不是语义质量评估。

```bash
RUN_OLLAMA_EMBEDDING_TEST=true ./mvnw -pl spring-ai -Dtest=OllamaEmbeddingTest test
./mvnw -pl spring-ai -Dtest=RagTest test
```

PowerShell: `$env:RUN_OLLAMA_EMBEDDING_TEST='true'` 后执行 `.\mvnw.cmd -pl spring-ai -Dtest=OllamaEmbeddingTest test`，结束后 Remove-Item Env:RUN_OLLAMA_EMBEDDING_TEST。

本次实际检查 JDK 21 可用；mvn、ollama 不在 PATH，GitHub Git DNS 失败，localhost:11434 连接失败。未执行 Maven、未部署模型、未运行真实测试。

官方 v2.1.0 源码：
- [OllamaEmbeddingModel](https://github.com/spring-projects/spring-ai/blob/v2.1.0/models/spring-ai-ollama/src/main/java/org/springframework/ai/ollama/OllamaEmbeddingModel.java)
- [OllamaApi](https://github.com/spring-projects/spring-ai/blob/v2.1.0/models/spring-ai-ollama/src/main/java/org/springframework/ai/ollama/api/OllamaApi.java)
- [OllamaEmbeddingProperties](https://github.com/spring-projects/spring-ai/blob/v2.1.0/auto-configurations/models/spring-ai-autoconfigure-model-ollama/src/main/java/org/springframework/ai/model/ollama/autoconfigure/OllamaEmbeddingProperties.java)

## 8.12 RAG REST 接口

[RagController](../../spring-ai/src/main/java/com/dc/rag/controller/RagController.java) 复用 RagService，启用 openai,ollama-embedding profiles 后可调用。同步 JSON，端口 9090。

- POST /api/rag/ingest：{"documents":[{"text":"JVM 垃圾回收负责回收不可达对象。","metadata":{"source":"demo"}}]}
- POST /api/rag/search：{"query":"JVM 垃圾回收"}
- POST /api/rag/basic：{"query":"JVM 垃圾回收"}
- `POST /api/rag/basic1` 接受与 `/search` 相同的 JSON 请求。两者共用 `SearchRequest` 构建逻辑。`basic1` 通过 `QuestionAnswerAdvisor` 检索符合条件的分块，用它们增强提示词，返回模型回答 `content` 和本次命中的 `documents`。
- POST /api/rag/modular：{"query":"JVM 垃圾回收"}

`POST /api/rag/search` 默认最多返回 3 个分块，相似度阈值为 0.7。可传 `topK`（1 至 100）和 `similarityThreshold`（0 至 1，含端点）。`knowledgeId` 和 `documentId` 对应分块 metadata 中的字符串字段，分别按值精确匹配，同时提供时取交集。文件入库流程会写入这两个字段，使用 `/api/rag/ingest` 手工入库时可在每条文档的 `metadata` 中指定。

```json
{"query":"JVM 垃圾回收","knowledgeId":"java","documentId":"gc","topK":5,"similarityThreshold":0.8}
```

入库返回 chunkCount 和 chunks，检索返回文档及 score。问答接口返回的 `content` 是模型回答，`/basic` 的 `documents` 来自 `response.context().get(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS)`（键名 `qa_retrieved_documents`），其中的分块是本次提供给模型参考的检索结果。入库最多 50 条，每条 20000 字符，query 最多 2000 字符。空白请求返回 400。当前共享知识库仅用于本地学习，问答会向现有 ChatModel 发送检索正文。

执行 `./mvnw -pl spring-ai -Dtest=RagControllerTest test` 可用 Mockito RagService 离线验证检索请求参数和响应。

下一章：[MCP / Agent Skills](09-mcp-skills.md)。
