package com.dc.rag.ingestion;

import com.dc.rag.ingestion.metadata.MetadataEnricher;
import com.dc.rag.ingestion.model.IngestionContext;
import com.dc.rag.ingestion.writer.VectorStoreRouter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

// 仅显式开启时执行，真实调用 Ollama Embedding 并写入 Qdrant。
@SpringBootTest
@ActiveProfiles("openai")
@EnabledIfEnvironmentVariable(named = "RUN_QDRANT_MOCK_DATA", matches = "true")
class QdrantMockDataTest {

    private static final int DOCUMENT_COUNT = 100;
    private static final int BATCH_SIZE = 10;

    @Autowired
    private VectorStoreRouter router;

    @Autowired
    private MetadataEnricher enricher;

    @Value("${app.qdrant.collection.java}")
    private String javaCollection;

    @Value("${app.qdrant.collection.product}")
    private String productCollection;

    @Value("${app.qdrant.collection.company}")
    private String companyCollection;

    @Test
    void insert100JavaDocuments() {
        List<String> topics = List.of(
                "JVM 内存区域：堆存储对象，线程栈保存栈帧，方法区保存类相关信息。",
                "G1 GC：将堆划分为 Region，优先回收收益较高的区域。",
                "ZGC：面向低停顿场景，采用并发垃圾回收机制。",
                "虚拟线程：JDK 21 正式提供虚拟线程，适合大量阻塞 I/O 任务。",
                "ConcurrentHashMap：支持并发访问，不允许 null 键和值。",
                "Spring Boot：通过自动配置减少应用基础设施配置。",
                "Spring 事务：代理模式下，同类内部调用可能绕过事务代理。",
                "CompletableFuture：支持异步任务组合和异常处理。",
                "MyBatis：通过映射配置将 SQL 与 Java 对象关联。",
                "Spring AI RAG：检索相关文档并将上下文交给聊天模型。"
        );
        List<String> scenarios = List.of(
                "接口延迟排查", "服务启动检查", "代码审查", "集成测试", "容量评估",
                "监控指标分析", "异常日志分析", "性能压测", "故障复盘", "技术培训"
        );
        seed(javaCollection, "mock-java", topics, scenarios);
    }

    @Test
    void insert100ProductDocuments() {
        List<String> topics = List.of(
                "智能客服：支持常见问题检索、人工转接和会话记录。",
                "知识库平台：支持文件上传、分块、向量检索和引用来源。",
                "订单系统：支持订单查询、状态流转和取消申请。",
                "库存系统：支持库存查询、预占和出入库记录。",
                "报表平台：支持指标筛选、趋势查看和报表导出。",
                "消息中心：支持站内信、通知模板和消息状态。",
                "权限平台：支持角色管理、菜单权限和数据范围配置。",
                "文件中心：支持文件上传、下载和版本管理。",
                "工单系统：支持问题登记、分派、处理和关闭。",
                "监控平台：支持服务指标、告警规则和历史事件查询。"
        );
        List<String> scenarios = List.of(
                "用户注册", "日常操作", "管理员配置", "权限检查", "数据导出",
                "异常处理", "操作审计", "系统升级", "客户培训", "验收测试"
        );
        seed(productCollection, "mock-product", topics, scenarios);
    }

    @Test
    void insert100CompanyDocuments() {
        List<String> topics = List.of(
                "考勤管理：员工通过考勤系统提交出勤记录，异常记录由主管审核。",
                "请假管理：提交请假申请后由相应负责人审批。",
                "费用报销：提交费用凭证和业务说明，经审批后由财务处理。",
                "差旅管理：出差前提交申请，结束后整理相关凭证。",
                "采购管理：提出采购需求，审批后执行采购并完成验收。",
                "信息安全：不得共享账户密码，敏感文件需要按权限访问。",
                "入职流程：办理员工信息登记、设备领取和基础培训。",
                "离职流程：完成工作交接、资产归还和账号权限回收。",
                "项目管理：项目组维护任务计划、风险记录和交付成果。",
                "会议管理：提前安排议程，会议后记录决议和责任人。"
        );
        List<String> scenarios = List.of(
                "研发部门", "产品部门", "运营部门", "财务部门", "人事部门",
                "行政部门", "销售部门", "客服部门", "采购部门", "信息技术部门"
        );
        seed(companyCollection, "mock-company", topics, scenarios);
    }

    private void seed(String collection, String knowledgeId,
                      List<String> topics, List<String> scenarios) {
        List<Document> documents = new ArrayList<>(DOCUMENT_COUNT);
        for (int i = 0; i < topics.size(); i++) {
            for (int j = 0; j < scenarios.size(); j++) {
                int number = i * scenarios.size() + j + 1;
                String documentId = String.format(Locale.ROOT, "%s-%03d", knowledgeId, number);
                String text = String.format(Locale.ROOT,
                        "模拟知识条目 %03d。主题：%s 适用场景：%s。此条目仅用于 RAG 检索测试。",
                        number, topics.get(i), scenarios.get(j));

                IngestionContext context = new IngestionContext(
                        knowledgeId, documentId, collection, documentId + ".txt", 512, 32);
                Document document = new Document(text, Map.of(
                        "source", "mock-data",
                        "mockData", true,
                        "topic", topics.get(i),
                        "scenario", scenarios.get(j),
                        "sequence", number
                ));
                // 每条模拟文本已经是独立分块，不再切分；复用正式入库元数据和稳定 UUID。
                documents.addAll(enricher.enrich(List.of(document), context));
            }
        }
        assertEquals(DOCUMENT_COUNT, documents.size());

        VectorStore store = router.get(collection);
        for (int offset = 0; offset < documents.size(); offset += BATCH_SIZE) {
            int end = Math.min(offset + BATCH_SIZE, documents.size());
            store.add(documents.subList(offset, end));
            System.out.printf("[%s] 已提交 %d/%d 条模拟文档%n", collection, end, DOCUMENT_COUNT);
        }

        // 验证可检索性（不把 TopK 返回数量当成 Collection 总数）。
        List<Document> hits = store.similaritySearch(SearchRequest.builder()
                .query(topics.getFirst())
                .topK(3)
                .similarityThreshold(0.0)
                .filterExpression("knowledgeId == '" + knowledgeId + "'")
                .build());
        org.junit.jupiter.api.Assertions.assertFalse(hits.isEmpty());
        for (Document hit : hits) {
            assertEquals(knowledgeId, hit.getMetadata().get("knowledgeId"));
        }
        System.out.printf("[%s] 模拟文档写入完成，检索验证返回 %d 条%n", collection, hits.size());
    }
}
