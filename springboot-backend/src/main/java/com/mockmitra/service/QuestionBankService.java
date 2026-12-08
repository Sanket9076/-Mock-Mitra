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
        return pickQuestion(techStack, null, askedQuestions);
    }

    public Optional<BankQuestion> pickQuestion(String techStack, String difficulty, List<String> askedQuestions) {
        String category = resolveCategory(techStack);
        if (category == null) {
            return Optional.empty();
        }

        List<BankQuestion> pool = questionBank.getOrDefault(category, Collections.emptyList());
        if (pool.isEmpty()) {
            return Optional.empty();
        }

        Set<String> askedSet = askedQuestions != null ? new HashSet<>(askedQuestions) : Collections.emptySet();
        List<BankQuestion> unasked = pool.stream()
                .filter(q -> q.question() != null && !askedSet.contains(q.question()))
                .toList();

        if (unasked.isEmpty()) {
            return Optional.empty();
        }

        String targetLevel = normalizeDifficulty(difficulty);
        List<BankQuestion> candidates = unasked;
        if (targetLevel != null) {
            List<BankQuestion> byLevel = unasked.stream()
                    .filter(q -> targetLevel.equals(normalizeDifficulty(q.level())))
                    .toList();
            if (!byLevel.isEmpty()) {
                candidates = byLevel;
            }
        }

        int index = ThreadLocalRandom.current().nextInt(candidates.size());
        return Optional.of(candidates.get(index));
    }

    public List<BankQuestion> getQuestionsForTrack(String techStack) {
        String category = resolveCategory(techStack);
        if (category == null) {
            return Collections.emptyList();
        }
        return questionBank.getOrDefault(category, Collections.emptyList());
    }

    String normalizeDifficulty(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("easy") || lower.contains("beg")) {
            return "easy";
        }
        if (lower.contains("med") || lower.contains("int")) {
            return "medium";
        }
        if (lower.contains("hard") || lower.contains("exp")) {
            return "hard";
        }
        return null;
    }

    String resolveCategory(String techStack) {
        if (techStack == null) {
            return null;
        }
        String normalized = techStack.toLowerCase(Locale.ROOT).trim();
        if (normalized.equals("all") || normalized.contains("all tracks")) {
            return "all";
        }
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
