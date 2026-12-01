package com.mockmitra.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Service
public class QuestionBankService {

    private static final Logger log = LoggerFactory.getLogger(QuestionBankService.class);

    public record BankQuestion(int id, String level, String question) {}

    private final ObjectMapper objectMapper;
    private Map<String, List<BankQuestion>> questionBank = new HashMap<>();

    public QuestionBankService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void loadQuestionBank() {
        ClassPathResource resource = new ClassPathResource("data/questions.json");
        if (!resource.exists()) {
            log.warn("Question bank resource data/questions.json not found");
            return;
        }
        try (InputStream is = resource.getInputStream()) {
            questionBank = objectMapper.readValue(is, new TypeReference<>() {});
            log.info("Loaded question bank categories: {}", questionBank.keySet());
        } catch (IOException e) {
            log.error("Failed to load question bank: {}", e.getMessage());
        }
    }

    public Optional<BankQuestion> pickQuestion(String techStack, List<String> askedQuestions) {
        String category = resolveCategory(techStack);
        if (category == null) {
            return Optional.empty();
        }

        List<BankQuestion> pool = questionBank.getOrDefault(category, Collections.emptyList());
        if (pool.isEmpty()) {
            return Optional.empty();
        }

        Set<String> askedSet = askedQuestions != null ? new HashSet<>(askedQuestions) : Collections.emptySet();
        List<BankQuestion> available = pool.stream()
                .filter(q -> q.question() != null && !askedSet.contains(q.question()))
                .toList();

        if (available.isEmpty()) {
            return Optional.empty();
        }

        int index = ThreadLocalRandom.current().nextInt(available.size());
        return Optional.of(available.get(index));
    }

    String resolveCategory(String techStack) {
        if (techStack == null) {
            return null;
        }
        String normalized = techStack.toLowerCase(Locale.ROOT);
        if (normalized.contains("mern")) {
            return "mern";
        }
        if (normalized.contains("node") || normalized.contains("back")) {
            return "backend";
        }
        if (normalized.contains("java")) {
            return "java";
        }
        if (normalized.contains("data")) {
            return "data_analyst";
        }
        return null;
    }
}
