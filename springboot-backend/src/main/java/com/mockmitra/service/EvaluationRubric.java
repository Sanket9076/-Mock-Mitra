package com.mockmitra.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fixed evaluation rubric, score anchors, Gemini response schemas, and validation helpers.
 */
public final class EvaluationRubric {

    private EvaluationRubric() {}

    public static final String FIXED_RUBRIC_PROMPT = """
            ### FIXED SCORING RUBRIC & ANCHORS (0-100 SCALE)
            Score each dimension independently using these strict anchors:
            - 0-20  (Unanswered / Off-Topic / Fundamentally Wrong): Blank, timeout, irrelevant, or severe factual errors.
            - 21-40 (Novice / Fragmented): Buzzwords only, missing core mechanism, or major conceptual gaps.
            - 41-60 (Developing / Surface-Level): Basic definition mostly right, lacks depth, examples, or trade-offs.
            - 61-80 (Proficient / Solid): Accurate, clear explanation covering core mechanics and practical usage.
            - 81-100 (Senior / Exemplary): Precise, thorough, explains internals, edge cases, trade-offs, and production impact.

            ### DIMENSIONS
            1. communication: Clarity, logical structure, conciseness, and minimal filler.
            2. technical_depth: Architectural reasoning, internals, trade-offs, and edge-case awareness.
            3. correctness: Factual accuracy and absence of technical misconceptions.
            4. confidence: Decisiveness, ownership, and completeness (0 if unanswered/timeout).
            5. overall: Holistic weighted score consistent with the 4 dimensions above.
            """;

    public static Map<String, Object> questionSchema() {
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "section", Map.of("type", "STRING"),
                        "difficulty", Map.of("type", "STRING"),
                        "question", Map.of("type", "STRING")
                ),
                "required", List.of("section", "difficulty", "question")
        );
    }

    public static Map<String, Object> finalReportSchema() {
        Map<String, Object> metricsSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "communication", intScoreSchema(),
                        "technical_depth", intScoreSchema(),
                        "correctness", intScoreSchema(),
                        "confidence", intScoreSchema(),
                        "overall", intScoreSchema()
                ),
                "required", List.of("communication", "technical_depth", "correctness", "confidence", "overall")
        );

        Map<String, Object> sectionItemSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "section_name", Map.of("type", "STRING"),
                        "score", intScoreSchema(),
                        "comments", Map.of("type", "STRING")
                ),
                "required", List.of("section_name", "score", "comments")
        );

        Map<String, Object> questionFeedbackItemSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "question", Map.of("type", "STRING"),
                        "score", intScoreSchema(),
                        "evidence_quote", Map.of("type", "STRING"),
                        "strengths", stringArraySchema(),
                        "weaknesses", stringArraySchema(),
                        "ideal_answer_summary", Map.of("type", "STRING")
                ),
                "required", List.of("question", "score", "evidence_quote", "strengths", "weaknesses", "ideal_answer_summary")
        );

        Map<String, Object> properties = new HashMap<>();
        properties.put("overall_score", intScoreSchema());
        properties.put("metrics", metricsSchema);
        properties.put("section_analysis", Map.of("type", "ARRAY", "items", sectionItemSchema));
        properties.put("question_feedback", Map.of("type", "ARRAY", "items", questionFeedbackItemSchema));
        properties.put("weak_areas", stringArraySchema());
        properties.put("improvement_plan", stringArraySchema());
        properties.put("personalized_tips", stringArraySchema());

        return Map.of(
                "type", "OBJECT",
                "properties", properties,
                "required", List.of(
                        "overall_score",
                        "metrics",
                        "section_analysis",
                        "question_feedback",
                        "weak_areas",
                        "improvement_plan",
                        "personalized_tips"
                )
        );
    }

    public static Map<String, Object> singleAnswerEvaluationSchema() {
        Map<String, Object> metricsSchema = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "communication", intScoreSchema(),
                        "technical_depth", intScoreSchema(),
                        "correctness", intScoreSchema(),
                        "confidence", intScoreSchema(),
                        "overall", intScoreSchema()
                ),
                "required", List.of("communication", "technical_depth", "correctness", "confidence", "overall")
        );

        Map<String, Object> properties = new HashMap<>();
        properties.put("score", intScoreSchema());
        properties.put("metrics", metricsSchema);
        properties.put("evidence_quote", Map.of("type", "STRING"));
        properties.put("strengths", stringArraySchema());
        properties.put("weaknesses", stringArraySchema());
        properties.put("improvements", stringArraySchema());
        properties.put("ideal_answer_summary", Map.of("type", "STRING"));

        return Map.of(
                "type", "OBJECT",
                "properties", properties,
                "required", List.of("score", "metrics", "evidence_quote", "strengths", "weaknesses", "improvements", "ideal_answer_summary")
        );
    }

    public static boolean isValidQuestion(Map<String, Object> data) {
        return data != null
                && data.get("question") instanceof String q
                && !q.isBlank()
                && data.get("section") instanceof String
                && data.get("difficulty") instanceof String;
    }

    public static boolean isValidFinalReport(Map<String, Object> data) {
        return isValidFinalReport(data, null);
    }

    public static boolean isValidFinalReport(Map<String, Object> data, List<Map<String, Object>> qnaHistory) {
        if (data == null || !(data.get("overall_score") instanceof Number)) {
            return false;
        }
        if (!(data.get("metrics") instanceof Map<?, ?> metrics)) {
            return false;
        }
        boolean hasAllMetrics = metrics.get("communication") instanceof Number
                && (metrics.get("technical_depth") instanceof Number || metrics.get("technical") instanceof Number)
                && metrics.get("correctness") instanceof Number
                && metrics.get("confidence") instanceof Number
                && metrics.get("overall") instanceof Number;
        if (!hasAllMetrics) {
            return false;
        }
        if (!(data.get("section_analysis") instanceof List<?>)
                || !(data.get("question_feedback") instanceof List<?> feedbackList)
                || !(data.get("weak_areas") instanceof List<?>)
                || !(data.get("improvement_plan") instanceof List<?>)
                || !(data.get("personalized_tips") instanceof List<?>)) {
            return false;
        }
        for (int i = 0; i < feedbackList.size(); i++) {
            if (!(feedbackList.get(i) instanceof Map<?, ?> qf)) {
                return false;
            }
            if (!(qf.get("evidence_quote") instanceof String quote)) {
                return false;
            }
            if (qnaHistory != null && !qnaHistory.isEmpty()) {
                String answer = findAnswerForFeedback(qf, i, qnaHistory);
                if (answer != null && !isEvidenceQuoteGrounded(quote, answer, clampScore(qf.get("score")))) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean isValidSingleEvaluation(Map<String, Object> data) {
        return isValidSingleEvaluation(data, null);
    }

    public static boolean isValidSingleEvaluation(Map<String, Object> data, String candidateAnswer) {
        if (data == null || !(data.get("score") instanceof Number)) {
            return false;
        }
        if (!(data.get("metrics") instanceof Map<?, ?> metrics)) {
            return false;
        }
        boolean baseValid = metrics.get("communication") instanceof Number
                && (metrics.get("technical_depth") instanceof Number || metrics.get("technical") instanceof Number)
                && metrics.get("correctness") instanceof Number
                && metrics.get("confidence") instanceof Number
                && metrics.get("overall") instanceof Number
                && data.get("evidence_quote") instanceof String
                && data.get("strengths") instanceof List<?>
                && data.get("weaknesses") instanceof List<?>
                && (data.get("ideal_answer_summary") instanceof String || data.get("ideal_answer") instanceof String);
        if (!baseValid) {
            return false;
        }
        if (candidateAnswer != null) {
            return isEvidenceQuoteGrounded((String) data.get("evidence_quote"), candidateAnswer, clampScore(data.get("score")));
        }
        return true;
    }

    public static boolean isEvidenceQuoteGrounded(String evidenceQuote, String candidateAnswer) {
        return isEvidenceQuoteGrounded(evidenceQuote, candidateAnswer, -1);
    }

    public static boolean isEvidenceQuoteGrounded(String evidenceQuote, String candidateAnswer, int score) {
        String normalizedAnswer = normalizeForQuoteMatch(candidateAnswer);
        String normalizedSanitized = normalizeForQuoteMatch(PromptSecurity.sanitizeUntrustedText(candidateAnswer));
        String normalizedQuote = normalizeForQuoteMatch(evidenceQuote);

        if (normalizedAnswer.isEmpty() || "[timeout / no response]".equals(normalizedAnswer)) {
            return (normalizedQuote.isEmpty() || "[no answer]".equals(normalizedQuote)) && (score < 0 || score <= 20);
        }
        if (normalizedQuote.isEmpty()) {
            return false;
        }
        int minQuoteLen = normalizedAnswer.length() < 4 ? normalizedAnswer.length() : 4;
        if (normalizedQuote.length() < minQuoteLen) {
            return false;
        }
        return normalizedAnswer.contains(normalizedQuote) || normalizedSanitized.contains(normalizedQuote);
    }

    private static String normalizeForQuoteMatch(String raw) {
        if (raw == null) {
            return "";
        }
        return raw
                .replace('“', '"')
                .replace('”', '"')
                .replace('‘', '\'')
                .replace('’', '\'')
                .replaceAll("\\s+", " ")
                .trim()
                .toLowerCase(Locale.ROOT);
    }

    private static String findAnswerForFeedback(Map<?, ?> qf, int index, List<Map<String, Object>> qnaHistory) {
        String qText = qf.get("question") instanceof String s ? s.trim() : "";
        if (!qText.isEmpty()) {
            for (Map<String, Object> item : qnaHistory) {
                Object rawQ = item.get("question");
                if (rawQ instanceof String hq && hq.trim().equalsIgnoreCase(qText)) {
                    Object ans = item.get("answer");
                    return ans != null ? String.valueOf(ans) : "";
                }
            }
        }
        if (index < qnaHistory.size()) {
            Object ans = qnaHistory.get(index).get("answer");
            return ans != null ? String.valueOf(ans) : "";
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> normalizeFinalReport(Map<String, Object> raw) {
        Map<String, Object> normalized = new HashMap<>(raw);
        normalized.put("overall_score", clampScore(raw.get("overall_score")));

        Map<String, Object> metricsIn = raw.get("metrics") instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Map.of();
        int communication = clampScore(metricsIn.get("communication"));
        int technicalDepth = metricsIn.containsKey("technical_depth")
                ? clampScore(metricsIn.get("technical_depth"))
                : clampScore(metricsIn.get("technical"));
        int correctness = clampScore(metricsIn.get("correctness"));
        int confidence = clampScore(metricsIn.get("confidence"));
        int overall = clampScore(metricsIn.getOrDefault("overall", raw.get("overall_score")));

        Map<String, Object> metricsOut = new HashMap<>();
        metricsOut.put("communication", communication);
        metricsOut.put("technical_depth", technicalDepth);
        metricsOut.put("technical", technicalDepth); // backward-compatible alias for existing UI consumers
        metricsOut.put("correctness", correctness);
        metricsOut.put("confidence", confidence);
        metricsOut.put("overall", overall);
        normalized.put("metrics", metricsOut);

        if (raw.get("section_analysis") instanceof List<?> sections) {
            List<Map<String, Object>> normalizedSections = new ArrayList<>();
            for (Object item : sections) {
                if (item instanceof Map<?, ?> s) {
                    Map<String, Object> sec = new HashMap<>((Map<String, Object>) s);
                    sec.put("score", clampScore(s.get("score")));
                    normalizedSections.add(sec);
                }
            }
            normalized.put("section_analysis", normalizedSections);
        }

        if (raw.get("question_feedback") instanceof List<?> qFeedbacks) {
            List<Map<String, Object>> normalizedFeedbacks = new ArrayList<>();
            for (Object item : qFeedbacks) {
                if (item instanceof Map<?, ?> qf) {
                    Map<String, Object> entry = new HashMap<>((Map<String, Object>) qf);
                    entry.put("score", clampScore(qf.get("score")));
                    entry.putIfAbsent("evidence_quote", "");
                    entry.putIfAbsent("strengths", List.of());
                    entry.putIfAbsent("weaknesses", List.of());
                    entry.putIfAbsent("ideal_answer_summary", "");
                    normalizedFeedbacks.add(entry);
                }
            }
            normalized.put("question_feedback", normalizedFeedbacks);
        }

        return normalized;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> normalizeSingleEvaluation(Map<String, Object> raw) {
        Map<String, Object> normalized = new HashMap<>(raw);
        normalized.put("score", clampScore(raw.get("score")));

        Map<String, Object> metricsIn = raw.get("metrics") instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Map.of();
        int technicalDepth = metricsIn.containsKey("technical_depth")
                ? clampScore(metricsIn.get("technical_depth"))
                : clampScore(metricsIn.get("technical"));

        Map<String, Object> metricsOut = new HashMap<>();
        metricsOut.put("communication", clampScore(metricsIn.get("communication")));
        metricsOut.put("technical_depth", technicalDepth);
        metricsOut.put("technical", technicalDepth);
        metricsOut.put("correctness", clampScore(metricsIn.get("correctness")));
        metricsOut.put("confidence", clampScore(metricsIn.get("confidence")));
        metricsOut.put("overall", clampScore(metricsIn.getOrDefault("overall", raw.get("score"))));
        normalized.put("metrics", metricsOut);

        String summary = raw.get("ideal_answer_summary") instanceof String s && !s.isBlank()
                ? s
                : (raw.get("ideal_answer") instanceof String legacy ? legacy : "");
        normalized.put("ideal_answer_summary", summary);
        normalized.put("ideal_answer", summary);
        return normalized;
    }

    public static Map<String, Object> resumeProfileSchema() {
        Map<String, Object> projectItem = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "name", Map.of("type", "STRING"),
                        "summary", Map.of("type", "STRING"),
                        "tech_stack", stringArraySchema()
                ),
                "required", List.of("name", "summary", "tech_stack")
        );

        Map<String, Object> properties = new HashMap<>();
        properties.put("skills", stringArraySchema());
        properties.put("projects", Map.of("type", "ARRAY", "items", projectItem));
        properties.put("recommended_track", Map.of("type", "STRING"));
        properties.put("experience_summary", Map.of("type", "STRING"));

        return Map.of(
                "type", "OBJECT",
                "properties", properties,
                "required", List.of("skills", "projects", "recommended_track", "experience_summary")
        );
    }

    public static boolean isValidResumeProfile(Map<String, Object> data) {
        return data != null
                && data.get("skills") instanceof List<?>
                && data.get("projects") instanceof List<?>
                && data.get("experience_summary") instanceof String;
    }

    public static Map<String, Object> codeReviewSchema() {
        Map<String, Object> properties = new HashMap<>();
        properties.put("code_correctness", intScoreSchema());
        properties.put("approach_quality", intScoreSchema());
        properties.put("style_score", intScoreSchema());
        properties.put("time_complexity", Map.of("type", "STRING"));
        properties.put("space_complexity", Map.of("type", "STRING"));
        properties.put("complexity_review", Map.of("type", "STRING"));
        properties.put("style_feedback", stringArraySchema());
        properties.put("strengths", stringArraySchema());
        properties.put("improvements", stringArraySchema());
        properties.put("review_summary", Map.of("type", "STRING"));

        return Map.of(
                "type", "OBJECT",
                "properties", properties,
                "required", List.of(
                        "code_correctness",
                        "approach_quality",
                        "style_score",
                        "time_complexity",
                        "space_complexity",
                        "complexity_review",
                        "style_feedback",
                        "strengths",
                        "improvements",
                        "review_summary"
                )
        );
    }

    public static boolean isValidCodeReview(Map<String, Object> data) {
        return data != null
                && data.get("code_correctness") instanceof Number
                && data.get("approach_quality") instanceof Number
                && data.get("style_score") instanceof Number
                && data.get("time_complexity") instanceof String
                && data.get("space_complexity") instanceof String
                && data.get("review_summary") instanceof String;
    }

    public static int clampScore(Object value) {
        if (value instanceof Number n) {
            return Math.max(0, Math.min(100, (int) Math.round(n.doubleValue())));
        }
        return 0;
    }

    private static Map<String, Object> intScoreSchema() {
        return Map.of("type", "INTEGER", "minimum", 0, "maximum", 100);
    }

    private static Map<String, Object> stringArraySchema() {
        return Map.of("type", "ARRAY", "items", Map.of("type", "STRING"));
    }
}
