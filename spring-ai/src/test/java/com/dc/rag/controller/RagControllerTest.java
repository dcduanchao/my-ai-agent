package com.dc.rag.controller;

import com.dc.rag.RagService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RagControllerTest {
    private final RagService service = mock(RagService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new RagController(service)).build();

    @Test
    void searchReturnsDocuments() throws Exception {
        when(service.search("JVM")).thenReturn(List.of(new Document("JVM GC")));
        mvc.perform(post("/api/rag/search").contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\"JVM\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].text").value("JVM GC"));
    }

    @Test
    void blankQueryRejectedWithoutModelCall() throws Exception {
        mvc.perform(post("/api/rag/modular").contentType(MediaType.APPLICATION_JSON)
                .content("{\"query\":\" \"}")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void ingestReturnsChunkCount() throws Exception {
        when(service.ingest(anyList())).thenReturn(List.of(new Document("JVM GC", Map.of("source", "demo"))));
        mvc.perform(post("/api/rag/ingest").contentType(MediaType.APPLICATION_JSON)
                .content("{\"documents\":[{\"text\":\"JVM GC\"}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.chunkCount").value(1));
    }
}
