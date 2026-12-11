package com.album.last.support.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Component
public class DeepSeekClient {

    private static final URI ENDPOINT = URI.create("https://api.deepseek.com/chat/completions");

    private final ObjectMapper json = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final Duration timeout;

    /** 读取后端配置，使用 DeepSeek 官方对话地址。 */
    @Autowired
    public DeepSeekClient(
            @Value("${app.deepseek.api-key:}") String apiKey,
            @Value("${app.deepseek.model:deepseek-flash}") String model,
            @Value("${app.deepseek.timeout-seconds:30}") long timeoutSeconds
    ) {
        this(ENDPOINT, apiKey, model, Duration.ofSeconds(timeoutSeconds));
    }

    /** 允许本地测试替换请求地址和超时时间。 */
    DeepSeekClient(URI endpoint, String apiKey, String model, Duration timeout) {
        this.endpoint = endpoint;
        this.apiKey = apiKey == null ? "" : apiKey.strip();
        this.model = model;
        this.timeout = timeout;
    }

    /** 发送一条用户消息并提取模型回复正文。 */
    public String chat(String prompt) {
        requireApiKey();
        requireText(prompt);
        return request(List.of(Map.of("role", "user", "content", prompt)), 128);
    }

    public String chat(String systemPrompt, String userMessage) {
        return chat(systemPrompt, userMessage, 128);
    }

    public String generate(String systemPrompt, String userMessage) {
        return chat(systemPrompt, userMessage, 512);
    }

    private String chat(String systemPrompt, String userMessage, int maxTokens) {
        requireApiKey();
        requireText(systemPrompt);
        requireText(userMessage);
        return request(List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userMessage)
        ), maxTokens);
    }

    private void requireApiKey() {
        if (apiKey.isBlank()) {
            throw new IllegalStateException("请先设置 DEEPSEEK_API_KEY");
        }
    }

    private static void requireText(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("消息不能为空");
        }
    }

    private String request(List<Map<String, String>> messages, int maxTokens) {
        Map<String, ?> payload = Map.of(
                "model", model,
                "messages", messages,
                "thinking", Map.of("type", "disabled"),
                "stream", false,
                "max_tokens", maxTokens
        );

        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response =
                    httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() / 100 != 2) {
                throw new IllegalStateException("DeepSeek 调用失败，HTTP " + response.statusCode());
            }

            JsonNode result = json.readTree(response.body());
            if (result != null && "length".equals(result.path("choices").path(0).path("finish_reason").asText())) {
                throw new IllegalStateException("DeepSeek 回复被截断");
            }
            JsonNode content = result == null ? null : result.path("choices").path(0).path("message").path("content");
            if (content == null || !content.isTextual() || content.asText().isBlank()) {
                throw new IllegalStateException("DeepSeek 未返回有效的回复正文");
            }
            return content.asText().strip();
        } catch (HttpTimeoutException e) {
            throw new IllegalStateException("DeepSeek 请求超时", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("DeepSeek 请求被中断", e);
        } catch (IOException e) {
            throw new IllegalStateException("DeepSeek 连接失败或响应无法解析", e);
        }
    }
}
