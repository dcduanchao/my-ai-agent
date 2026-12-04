package com.dc.config;

import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;

import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HuggingFaceMcpConfigTest {

    @ParameterizedTest
    @CsvSource({
            "qwen-image, ' test-token ', Bearer test-token",
            "qwen-image, '',",
            "qwen-image, '   ',",
            "other-server, test-token,"
    })
    void sendsAuthorizationOnlyForConfiguredSpace(String connectionName, String token, String expectedHeader)
            throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> receivedHeader = new AtomicReference<>();
        server.createContext("/mcp", exchange -> {
            receivedHeader.set(exchange.getRequestHeaders().getFirst(HttpHeaders.AUTHORIZATION));
            exchange.sendResponseHeaders(202, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            HttpClientStreamableHttpTransport.Builder builder = HttpClientStreamableHttpTransport.builder(url);
            new HuggingFaceMcpConfig().huggingFaceAuthorization(token).customize(connectionName, builder);
            HttpClientStreamableHttpTransport transport = builder.build();
            try {
                transport.sendMessage(new JSONRPCNotification("notifications/initialized")).block(Duration.ofSeconds(5));
                assertEquals(expectedHeader, receivedHeader.get());
            } finally {
                transport.closeGracefully().block(Duration.ofSeconds(5));
            }
        } finally {
            server.stop(0);
        }
    }
}
