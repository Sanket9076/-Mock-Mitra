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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Service
public class CodingProblemService {

    private static final Logger log = LoggerFactory.getLogger(CodingProblemService.class);

    public record ExampleCase(String input, String output, String explanation) {}
    public record TestCase(int id, String stdin, String expectedOutput, boolean hidden) {}
    public record CodingProblem(
            String id,
            String track,
            String title,
            String difficulty,
            String description,
            List<ExampleCase> examples,
            Map<String, String> starterCode,
            List<TestCase> testCases
    ) {}

    private final ObjectMapper objectMapper;
    private List<CodingProblem> problems = List.of();

    public CodingProblemService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @PostConstruct
    public void loadProblems() {
        ClassPathResource resource = new ClassPathResource("data/coding-problems.json");
        if (!resource.exists()) {
            log.warn("Curated coding problems file data/coding-problems.json not found");
            return;
        }
        try (InputStream is = resource.getInputStream()) {
            problems = objectMapper.readValue(is, new TypeReference<>() {});
            log.info("Loaded {} curated coding problems", problems.size());
        } catch (IOException e) {
            log.error("Failed to load coding problems: {}", e.getMessage());
        }
    }

    public List<Map<String, Object>> getProblemsForTrack(String track) {
        String normalizedTrack = normalizeTrack(track);
        List<CodingProblem> filtered = "all".equals(normalizedTrack)
                ? problems
                : problems.stream().filter(p -> normalizedTrack.equals(p.track())).toList();

        if (filtered.isEmpty()) {
            filtered = problems.stream().limit(2).toList();
        }
        return filtered.stream().map(this::toPublicView).toList();
    }

    public Optional<CodingProblem> findById(String problemId) {
        if (problemId == null || problemId.isBlank()) {
            return Optional.empty();
        }
        return problems.stream().filter(p -> problemId.equals(p.id())).findFirst();
    }

    private Map<String, Object> toPublicView(CodingProblem p) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("id", p.id());
        view.put("track", p.track());
        view.put("title", p.title());
        view.put("difficulty", p.difficulty());
        view.put("description", p.description());
        view.put("examples", p.examples() != null ? p.examples() : List.of());
        view.put("starterCode", p.starterCode() != null ? p.starterCode() : Collections.emptyMap());
        List<Map<String, Object>> visibleCases = (p.testCases() != null ? p.testCases() : List.<TestCase>of())
                .stream()
                .map(tc -> {
                    Map<String, Object> tcMap = new LinkedHashMap<>();
                    tcMap.put("id", tc.id());
                    tcMap.put("hidden", tc.hidden());
                    tcMap.put("stdin", tc.hidden() ? "[Hidden test case]" : tc.stdin());
                    tcMap.put("expectedOutput", tc.hidden() ? "[Hidden]" : tc.expectedOutput());
                    return tcMap;
                })
                .toList();
        view.put("testCases", visibleCases);
        return view;
    }

    String normalizeTrack(String track) {
        if (track == null || track.isBlank()) {
            return "backend";
        }
        String lower = track.toLowerCase(Locale.ROOT).trim();
        if (lower.equals("all") || lower.contains("all tracks")) return "all";
        if (lower.contains("mern")) return "mern";
        if (lower.contains("java")) return "java";
        if (lower.contains("data")) return "data_analyst";
        if (lower.contains("node") || lower.contains("back")) return "backend";
        return "backend";
    }
}
