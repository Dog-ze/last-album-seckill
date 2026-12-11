package com.album.last.support.ai;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Component
public class FanPlatformKnowledgeBase {
    private final Map<String, Article> articles = new LinkedHashMap<>();
    private final String catalog;

    public FanPlatformKnowledgeBase() throws IOException {
        try (var input = new ClassPathResource("support-kb/articles.json").getInputStream()) {
            List<Article> loaded = new ObjectMapper().readValue(input, new TypeReference<>() {});
            for (Article article : loaded) {
                if (article.id() == null || !article.id().matches("[A-Z][A-Z0-9_]*")
                        || article.whenToUse() == null || article.whenToUse().isBlank()
                        || article.answer() == null || article.answer().isBlank()
                        || articles.putIfAbsent(article.id(), article) != null) {
                    throw new IllegalStateException("无效或重复的客服文档");
                }
            }
        }
        catalog = articles.values().stream()
                .map(article -> "DOC/" + article.id() + " " + article.whenToUse())
                .collect(Collectors.joining("\n"));
    }

    String catalog() {
        return catalog;
    }

    Optional<String> answer(String id) {
        return Optional.ofNullable(articles.get(id)).map(Article::answer);
    }

    private record Article(String id, String whenToUse, String answer) {}
}
