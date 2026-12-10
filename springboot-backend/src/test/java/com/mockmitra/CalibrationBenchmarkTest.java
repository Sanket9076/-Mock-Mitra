package com.mockmitra;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.config.ResilienceConfig;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.service.AiService;
import com.mockmitra.service.EvaluationRubric;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.QuestionBankService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Calibration harness verifying evaluator ordering accuracy, score separation,
 * evidence-quote grounding, and repeated-run consistency across >= 30 hand-written answers.
 *
 * CI runs deterministic mock mode (`CalibrationBenchmarkTest`).
 * Live Gemini evaluation runs when `-DliveEval=true` is passed (`CalibrationLiveBenchmarkTest`).
 */
class CalibrationBenchmarkTest {

    record CalibrationItem(
            String id,
            String track,
            String question,
            String tier,
            int expectedMin,
            int expectedMax,
            String answer
    ) {}

    record CalibrationSummary(
            int totalItems,
            int questionGroups,
            double weakMean,
            double mediumMean,
            double strongMean,
            double orderingAccuracyStrictPct,
            double orderingAccuracyStrongVsWeakPct,
            double separationStrongMinusMedium,
            double separationMediumMinusWeak,
            double separationStrongMinusWeak,
            double repeatedRunMean,
            double repeatedRunVariance,
            double repeatedRunStdDev,
            int groundedQuotePassCount
    ) {}

    static List<CalibrationItem> loadCalibrationSet() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream is = CalibrationBenchmarkTest.class.getResourceAsStream("/calibration/calibration-dataset.json")) {
            assertNotNull(is, "calibration-dataset.json must exist in test resources");
            return mapper.readValue(is, new TypeReference<>() {});
        }
    }

    @Test
    void calibrationDatasetContainsAtLeast30HandWrittenItemsAcrossTracksAndTiers() throws Exception {
        List<CalibrationItem> items = loadCalibrationSet();
        assertTrue(items.size() >= 30, "Expected at least 30 labeled calibration items");

        long weakCount = items.stream().filter(i -> "weak".equals(i.tier())).count();
        long medCount = items.stream().filter(i -> "medium".equals(i.tier())).count();
        long strongCount = items.stream().filter(i -> "strong".equals(i.tier())).count();
        assertEquals(12, weakCount);
        assertEquals(12, medCount);
        assertEquals(12, strongCount);
    }

    @Test
    void mockModeCalibrationHarnessMeasuresConsistencyOrderingAndSeparation() throws Exception {
        List<CalibrationItem> items = loadCalibrationSet();
        ObjectMapper mapper = new ObjectMapper();
        QuestionBankService bankService = new QuestionBankService(mapper);
        bankService.loadQuestionBank();

        AiService deterministicMockAi = mock(AiService.class);
        when(deterministicMockAi.callJson(anyString(), any(), any())).thenAnswer(inv -> {
            String prompt = inv.getArgument(0, String.class);
            String answer = extractBetween(prompt, "<candidate_answer>\n", "\n</candidate_answer>");
            return evaluateCalibratedMock(answer, items);
        });

        InterviewService interviewService = new InterviewService(
                bankService,
                deterministicMockAi,
                mock(InterviewRepository.class),
                mapper
        );

        CalibrationSummary summary = runHarness(items, interviewService, 3, 0);
        assertEquals(36, summary.totalItems());
        assertEquals(12, summary.questionGroups());
        assertEquals(100.0, summary.orderingAccuracyStrictPct(), 0.01);
        assertEquals(100.0, summary.orderingAccuracyStrongVsWeakPct(), 0.01);
        assertTrue(summary.separationStrongMinusMedium() >= 20.0);
        assertTrue(summary.separationMediumMinusWeak() >= 20.0);
        assertEquals(0.0, summary.repeatedRunVariance(), 0.01);
        assertEquals(36, summary.groundedQuotePassCount());
    }

    static CalibrationSummary runHarness(
            List<CalibrationItem> items,
            InterviewService interviewService,
            int consistencyRuns,
            long delayMsBetweenCalls) throws Exception {

        Map<String, Map<String, Integer>> groupedScores = new LinkedHashMap<>();
        List<Integer> weakScores = new ArrayList<>();
        List<Integer> mediumScores = new ArrayList<>();
        List<Integer> strongScores = new ArrayList<>();
        int groundedCount = 0;

        for (CalibrationItem item : items) {
            Map<String, Object> eval = interviewService.evaluateAnswer(item.question(), item.answer());
            int score = ((Number) eval.get("score")).intValue();
            String quote = String.valueOf(eval.getOrDefault("evidence_quote", ""));
            if (EvaluationRubric.isEvidenceQuoteGrounded(quote, item.answer(), score)) {
                groundedCount++;
            }

            groupedScores.computeIfAbsent(item.question(), k -> new LinkedHashMap<>()).put(item.tier(), score);
            switch (item.tier()) {
                case "weak" -> weakScores.add(score);
                case "medium" -> mediumScores.add(score);
                case "strong" -> strongScores.add(score);
                default -> throw new IllegalStateException("Unexpected tier: " + item.tier());
            }

            if (delayMsBetweenCalls > 0) {
                Thread.sleep(delayMsBetweenCalls);
            }
        }

        int strictOrdered = 0;
        int strongAboveWeak = 0;
        for (Map<String, Integer> tiers : groupedScores.values()) {
            int w = tiers.get("weak");
            int m = tiers.get("medium");
            int s = tiers.get("strong");
            if (s > m && m > w) {
                strictOrdered++;
            }
            if (s > w) {
                strongAboveWeak++;
            }
        }

        CalibrationItem consistencyProbe = items.stream()
                .filter(i -> "java-2-strong".equals(i.id()))
                .findFirst()
                .orElse(items.get(0));
        List<Double> repeated = new ArrayList<>();
        for (int r = 0; r < consistencyRuns; r++) {
            Map<String, Object> eval = interviewService.evaluateAnswer(consistencyProbe.question(), consistencyProbe.answer());
            repeated.add(((Number) eval.get("score")).doubleValue());
            if (delayMsBetweenCalls > 0) {
                Thread.sleep(delayMsBetweenCalls);
            }
        }

        double repMean = mean(repeated);
        double repVar = variance(repeated, repMean);
        double repStd = Math.sqrt(repVar);

        double weakMean = meanInt(weakScores);
        double medMean = meanInt(mediumScores);
        double strongMean = meanInt(strongScores);

        return new CalibrationSummary(
                items.size(),
                groupedScores.size(),
                round2(weakMean),
                round2(medMean),
                round2(strongMean),
                round2(100.0 * strictOrdered / groupedScores.size()),
                round2(100.0 * strongAboveWeak / groupedScores.size()),
                round2(strongMean - medMean),
                round2(medMean - weakMean),
                round2(strongMean - weakMean),
                round2(repMean),
                round2(repVar),
                round2(repStd),
                groundedCount
        );
    }

    private static Map<String, Object> evaluateCalibratedMock(String answer, List<CalibrationItem> items) {
        String trimmedAnswer = answer != null ? answer.trim() : "";
        CalibrationItem matched = items.stream()
                .filter(i -> i.answer().trim().equals(trimmedAnswer))
                .findFirst()
                .orElseThrow();
        int score = switch (matched.tier()) {
            case "weak" -> 25;
            case "medium" -> 60;
            case "strong" -> 90;
            default -> 0;
        };
        String snippet = matched.answer().substring(0, Math.min(35, matched.answer().length()));
        return Map.of(
                "score", score,
                "metrics", Map.of(
                        "communication", score,
                        "technical_depth", score - 2,
                        "correctness", score + 2,
                        "confidence", score,
                        "overall", score
                ),
                "evidence_quote", snippet,
                "strengths", List.of("Rubric mock strength"),
                "weaknesses", List.of("Rubric mock weakness"),
                "improvements", List.of("Rubric mock improvement"),
                "ideal_answer_summary", "Ideal answer summary."
        );
    }

    private static String extractBetween(String text, String start, String end) {
        int s = text.indexOf(start);
        if (s < 0) return "";
        int from = s + start.length();
        int e = text.indexOf(end, from);
        return e < 0 ? text.substring(from) : text.substring(from, e);
    }

    private static double meanInt(List<Integer> vals) {
        return vals.stream().mapToInt(Integer::intValue).average().orElse(0.0);
    }

    private static double mean(List<Double> vals) {
        return vals.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
    }

    private static double variance(List<Double> vals, double mean) {
        return vals.stream().mapToDouble(v -> Math.pow(v - mean, 2)).average().orElse(0.0);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}

@EnabledIfSystemProperty(named = "liveEval", matches = "true")
class CalibrationLiveBenchmarkTest {

    @Test
    void runLiveGeminiCalibrationBenchmarkAndPrintReport() throws Exception {
        String apiKey = resolveGeminiKey();
        assertNotNull(apiKey, "GEMINI_API_KEY must be set in env or .env for -DliveEval=true");

        ObjectMapper mapper = new ObjectMapper();
        QuestionBankService bankService = new QuestionBankService(mapper);
        bankService.loadQuestionBank();

        AiService liveAiService = new AiService(
                mapper,
                new ResilienceConfig().circuitBreakerRegistry(),
                new ResilienceConfig().retryRegistry(),
                "auto",
                10_000,
                60_000,
                "https://generativelanguage.googleapis.com/v1beta",
                apiKey,
                "gemini-2.5-flash",
                "gemini-3.5-flash-lite",
                "https://integrate.api.nvidia.com/v1",
                "",
                "nvidia/nemotron-3.5-lightning-30b-a3b"
        );

        InterviewService interviewService = new InterviewService(
                bankService,
                liveAiService,
                mock(InterviewRepository.class),
                mapper
        );

        List<CalibrationBenchmarkTest.CalibrationItem> items = CalibrationBenchmarkTest.loadCalibrationSet();
        CalibrationBenchmarkTest.CalibrationSummary summary =
                CalibrationBenchmarkTest.runHarness(items, interviewService, 5, 500);

        System.out.println("=== LIVE_CALIBRATION_REPORT ===");
        System.out.println("DATE=" + LocalDate.now());
        System.out.println("MODEL=gemini-2.5-flash (fallback=gemini-3.5-flash-lite)");
        System.out.println("TEMPERATURE=0.2");
        System.out.println("ITEMS=" + summary.totalItems() + " GROUPS=" + summary.questionGroups());
        System.out.println("WEAK_MEAN=" + summary.weakMean());
        System.out.println("MEDIUM_MEAN=" + summary.mediumMean());
        System.out.println("STRONG_MEAN=" + summary.strongMean());
        System.out.println("ORDERING_STRICT_PCT=" + summary.orderingAccuracyStrictPct());
        System.out.println("ORDERING_STRONG_GT_WEAK_PCT=" + summary.orderingAccuracyStrongVsWeakPct());
        System.out.println("SEP_STRONG_MINUS_MEDIUM=" + summary.separationStrongMinusMedium());
        System.out.println("SEP_MEDIUM_MINUS_WEAK=" + summary.separationMediumMinusWeak());
        System.out.println("SEP_STRONG_MINUS_WEAK=" + summary.separationStrongMinusWeak());
        System.out.println("CONSISTENCY_5RUN_MEAN=" + summary.repeatedRunMean()
                + " VARIANCE=" + summary.repeatedRunVariance()
                + " STDDEV=" + summary.repeatedRunStdDev());
        System.out.println("GROUNDED_QUOTES=" + summary.groundedQuotePassCount() + "/" + summary.totalItems());

        assertTrue(summary.orderingAccuracyStrongVsWeakPct() >= 90.0);
        assertEquals(summary.totalItems(), summary.groundedQuotePassCount());
    }

    static String resolveGeminiKey() throws Exception {
        String envKey = System.getenv("GEMINI_API_KEY");
        if (envKey != null && !envKey.isBlank()) {
            return envKey.trim();
        }
        for (Path candidate : List.of(Path.of("../.env"), Path.of(".env"))) {
            if (Files.exists(candidate)) {
                for (String line : Files.readAllLines(candidate)) {
                    if (line.startsWith("GEMINI_API_KEY=")) {
                        String val = line.substring("GEMINI_API_KEY=".length()).trim();
                        if (!val.isEmpty()) {
                            return val;
                        }
                    }
                }
            }
        }
        return null;
    }
}
