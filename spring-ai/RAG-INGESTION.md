# RAG 文档入库

Java 包 com.dc.rag.ingestion，复用现有 QdrantConfig 的 javaVectorStore、productVectorStore、companyVectorStore 及 Ollama EmbeddingModel。无需新增 QdrantClient。Collection 参数必须为现有配置名称。启用 openai profile（现有默认配置），确保 Ollama、Qdrant 可用。

## 接口

```bash
curl -X POST http://localhost:9090/api/rag/ingestion/documents \
  -F 'file=@example.txt' -F 'knowledgeId=kb1' -F 'documentId=doc1' \
  -F 'collection=java_docs'
```

返回 taskId。GET /api/rag/ingestion/tasks/{taskId} 查询状态。可选 chunkSize=512、overlap=32。上传上限还受 Spring Boot multipart 配置限制，按需设置 spring.servlet.multipart.max-file-size=10MB 和 spring.servlet.multipart.max-request-size=11MB。

```bash
curl -X POST http://localhost:9090/api/rag/ingestion/search \
  -H 'Content-Type: application/json' \
  -d '{"collection":"java_docs","knowledgeId":"kb1","query":"JVM"}'
```

流程：Reader → Processor → Splitter → MetadataEnricher → VectorWriter（VectorStore.add 内部向量化）。PDF、TXT、Markdown、Word、PPT、HTML；扫描 PDF 不含 OCR。

稳定 UUID 支持重复上传覆盖，全部新分块写入后清理多余旧分块；失败可能留下部分数据。同一进程限制同文档并发，任务及文件仅在内存中保留，重启丢失；失败可重新上传同一 documentId。未实现 MySQL、MinIO、持久化任务、权限校验、多租户、原子索引版本切换；仅用于本地学习，不要直接暴露公网。原 /api/rag/basic 与 /modular 仍使用 javaVectorStore，且不按 knowledgeId 过滤；新检索接口按 knowledgeId 过滤。

## 单元测试

```bash
mvn -f spring-ai/pom.xml -Dtest=MetadataEnricherTest,IngestionPipelineTest,RagTest test
```

从仓库根目录执行。需要 JDK 21 和项目指定 BOM。

## 模拟数据（每个 Collection 100 条）

启动本地 Ollama、Qdrant 并准备 openai profile 所需配置，然后从仓库根目录显式运行：

```bash
RUN_QDRANT_MOCK_DATA=true mvn -f spring-ai/pom.xml -Dtest=QdrantMockDataTest test
```

分别写入 java_docs（mock-java）、product_docs（mock-product）、company_docs（mock-company），每个 100 条，共 300 条。复用现有 EmbeddingModel、VectorStoreRouter 和 MetadataEnricher；每条文本为一个预切分 chunk，每批 10 条。稳定 UUID 保证重复执行覆盖这批模拟数据，不清除已有业务数据。默认不执行，不在应用启动时插入。模拟产品和制度内容不代表真实产品或企业政策。
