package com.album.last.support.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DeepSeekClientTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void postsAuthenticatedChatRequestAndExtractsChineseReply() throws IOException {
        var captured = new AtomicReference<Request>();
        DeepSeekClient client = client((exchange) -> {
            captured.set(new Request(exchange.getRequestMethod(),
                    exchange.getRequestHeaders().getFirst("Authorization"),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestBody().readAllBytes()));
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"  接入成功。  "}}]}
                    """);
        }, Duration.ofSeconds(5));

        assertEquals("接入成功。", client.chat("你好"));
        Request request = captured.get();
        assertEquals("POST", request.method());
        assertEquals("Bearer test-key", request.authorization());
        assertEquals("application/json", request.contentType());

        var body = new ObjectMapper().readTree(request.body());
        assertEquals("deepseek-flash", body.required("model").asText());
        assertEquals("user", body.at("/messages/0/role").asText());
        assertEquals("你好", body.at("/messages/0/content").asText());
        assertEquals("disabled", body.at("/thinking/type").asText());
        assertEquals("false", body.required("stream").asText());
        assertEquals(128, body.required("max_tokens").asInt());
    }

    @Test
    void sendsClassificationRulesAndUserMessageInSeparateRoles() throws IOException {
        var captured = new AtomicReference<byte[]>();
        DeepSeekClient client = client(exchange -> {
            captured.set(exchange.getRequestBody().readAllBytes());
            respond(exchange, 200, """
                    {"choices":[{"message":{"content":"OUT_OF_SCOPE"}}]}
                    """);
        }, Duration.ofSeconds(5));

        assertEquals("OUT_OF_SCOPE", client.chat("只返回分类编号", "写一个冒泡排序"));
        var body = new ObjectMapper().readTree(captured.get());
        assertEquals(2, body.required("messages").size());
        assertEquals("system", body.at("/messages/0/role").asText());
        assertEquals("只返回分类编号", body.at("/messages/0/content").asText());
        assertEquals("user", body.at("/messages/1/role").asText());
        assertEquals("写一个冒泡排序", body.at("/messages/1/content").asText());
    }

    @Test
    void rejectsMissingCredentialsAndBlankPromptsBeforeCallingProvider() {
        assertEquals("请先设置 DEEPSEEK_API_KEY",
                assertThrows(IllegalStateException.class,
                        () -> new DeepSeekClient(" ", "deepseek-flash", 30).chat("你好")).getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> new DeepSeekClient("test-key", "deepseek-flash", 30).chat(" "));
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 429, 503})
    void reportsHttpStatusWithoutExposingProviderBody(int status) throws IOException {
        DeepSeekClient client = client(exchange -> respond(exchange, status,
                "{\"error\":\"provider diagnostics\"}"), Duration.ofSeconds(5));
        assertEquals("DeepSeek 调用失败，HTTP " + status,
                assertThrows(IllegalStateException.class, () -> client.chat("你好")).getMessage());
    }

    @Test
    void rejectsMissingReplyContent() throws IOException {
        DeepSeekClient client = client(exchange -> respond(exchange, 200, "{\"choices\":[]}"),
                Duration.ofSeconds(5));
        assertEquals("DeepSeek 未返回有效的回复正文",
                assertThrows(IllegalStateException.class, () -> client.chat("你好")).getMessage());
    }

    @Test
    void reportsRequestTimeout() throws IOException {
        var release = new CountDownLatch(1);
        DeepSeekClient client = client(exchange -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                exchange.close();
            }
        }, Duration.ofMillis(500));

        try {
            var failure = assertThrows(IllegalStateException.class, () -> client.chat("你好"));
            assertEquals("DeepSeek 请求超时", failure.getMessage());
            assertInstanceOf(HttpTimeoutException.class, failure.getCause());
        } finally {
            release.countDown();
        }
    }

    @Test
    void generatedRepliesUseLargerBudgetAndRejectTruncation() throws IOException {
        var captured = new AtomicReference<byte[]>();
        var model = client(exchange -> {
            captured.set(exchange.getRequestBody().readAllBytes());
            respond(exchange, 200, """
                    {"choices":[{"finish_reason":"length","message":{"content":"未完成"}}]}
                    """);
        }, Duration.ofSeconds(5));
        assertThrows(IllegalStateException.class, () -> model.generate("客服规则", "用户问题"));
        assertEquals(512, new ObjectMapper().readTree(captured.get()).required("max_tokens").asInt());
    }

    private DeepSeekClient client(com.sun.net.httpserver.HttpHandler handler, Duration timeout) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", handler);
        server.start();
        URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
        return new DeepSeekClient(endpoint, "test-key", "deepseek-flash", timeout);
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] content = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, content.length);
        try (var output = exchange.getResponseBody()) {
            output.write(content);
        }
    }

    private record Request(String method, String authorization, String contentType, byte[] body) {}
}
