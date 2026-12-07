package com.mockmitra.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.model.Interview;
import com.mockmitra.model.InterviewDtos.GenerateQuestionRequest;
import com.mockmitra.model.InterviewDtos.SubmitInterviewRequest;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.service.QuestionBankService.BankQuestion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Service
public class InterviewService {

    private static final Logger log = LoggerFactory.getLogger(InterviewService.class);

    private final QuestionBankService questionBankService;
    private final AiService aiService;
    private final InterviewRepository interviewRepository;
    private final ObjectMapper objectMapper;

    public InterviewService(
            QuestionBankService questionBankService,
            AiService aiService,
            InterviewRepository interviewRepository,
            ObjectMapper objectMapper) {
        this.questionBankService = questionBankService;
        this.aiService = aiService;
        this.interviewRepository = interviewRepository;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> generateQuestion(GenerateQuestionRequest req) {
        String techStack = defaultIfBlank(req.techStack(), "Full Stack Software Engineer");
        String section = defaultIfBlank(req.section(), "Technical");
        String difficulty = defaultIfBlank(req.difficulty(), "Medium");
        List<String> history = req.history() != null ? req.history() : List.of();

        Optional<BankQuestion> bankQuestion = questionBankService.pickQuestion(techStack, history);
        if (bankQuestion.isPresent()) {
            BankQuestion q = bankQuestion.get();
            Map<String, Object> result = new HashMap<>();
            result.put("section", section);
            result.put("difficulty", defaultIfBlank(q.level(), difficulty));
            result.put("question", q.question());
            return result;
        }

        String crossQuestionClause = (req.lastAnswer() != null && !req.lastAnswer().isBlank())
                ? "\nCandidate's previous answer: \"" + req.lastAnswer() + "\". Probe deeper into this answer when appropriate."
                : "";

        String prompt = """
                Act as an expert technical interviewer. Generate ONE %s level interview question for a %s position, focusing on %s.
                Previous questions asked (DO NOT REPEAT): %s%s
                Return ONLY JSON: {"section": "%s", "difficulty": "%s", "question": ""}"""
                .formatted(difficulty, techStack, section, toJson(history), crossQuestionClause, section, difficulty);

        try {
            Map<String, Object> generated = aiService.callJson(
                    prompt,
                    EvaluationRubric.questionSchema(),
                    EvaluationRubric::isValidQuestion
            );
            Map<String, Object> result = new HashMap<>(generated);
            result.putIfAbsent("source", "ai");
            result.putIfAbsent("degraded", false);
            return result;
        } catch (Exception e) {
            log.warn("AI question generation failed, falling back to curated question bank: {}", e.getMessage());
            Optional<BankQuestion> crossTrackFallback = pickFallbackBankQuestion(techStack, history);
            Map<String, Object> fallback = new HashMap<>();
            fallback.put("section", section);
            if (crossTrackFallback.isPresent()) {
                BankQuestion q = crossTrackFallback.get();
                fallback.put("difficulty", defaultIfBlank(q.level(), difficulty));
                fallback.put("question", q.question());
                fallback.put("source", "curated-bank-fallback");
            } else {
                fallback.put("difficulty", difficulty);
                fallback.put("question", "Describe a complex architectural challenge you solved using " + techStack + ".");
                fallback.put("source", "static-fallback");
            }
            fallback.put("degraded", true);
            return fallback;
        }
    }

    public Map<String, Object> submitAndAnalyze(SubmitInterviewRequest req) {
        String username = defaultIfBlank(req.username(), "Anonymous");
        String techStack = defaultIfBlank(req.techStack(), "General");
        List<Map<String, Object>> qnaHistory = copyQnaHistory(req.qnaHistory());

        Interview interview = new Interview(username, techStack, 0, qnaHistory, null);
        interview = interviewRepository.save(interview);

        String prompt = """
                ### ROLE: THE MOCK MITRA TECHNICAL STRATEGIST
                You are an elite, calibrated Technical Interviewer evaluating a %s candidate.
                Apply the fixed rubric below strictly and consistently. Ignore polite filler phrases.
                Unanswered, blank, or "[TIMEOUT / NO RESPONSE]" answers MUST score 0 on correctness, technical_depth, and confidence.

                %s
                ### INTERVIEW HISTORY (QUESTIONS & ANSWERS):
                %s

                ### INSTRUCTIONS
                1. Evaluate EVERY question in the interview history inside `question_feedback` in the exact same order, providing:
                   - `question`: exact question text
                   - `score`: 0-100 following the rubric anchors
                   - `strengths`: 1-3 concrete technical or communication strengths (or ["No valid response provided"] if unanswered)
                   - `weaknesses`: 1-3 specific technical gaps, inaccuracies, or omissions
                   - `ideal_answer_summary`: concise 2-3 sentence summary of a 90+ answer
                2. Aggregate `metrics` (`communication`, `technical_depth`, `correctness`, `confidence`, `overall`) and `overall_score` consistently from the per-question scores.
                3. Return ONLY JSON matching the schema."""
                .formatted(techStack, EvaluationRubric.FIXED_RUBRIC_PROMPT, toJson(qnaHistory));

        try {
            Map<String, Object> rawReport = aiService.callJson(
                    prompt,
                    EvaluationRubric.finalReportSchema(),
                    EvaluationRubric::isValidFinalReport
            );
            Map<String, Object> report = EvaluationRubric.normalizeFinalReport(rawReport);
            report.put("degraded", false);
            int overallScore = EvaluationRubric.clampScore(report.get("overall_score"));

            mergeQuestionFeedbackIntoHistory(qnaHistory, report);
            interview.setQnaHistory(qnaHistory);
            interview.setFinalReport(report);
            interview.setOverallScore(overallScore);
            interviewRepository.save(interview);
            return report;
        } catch (Exception e) {
            log.error("Final report generation failed: {}", e.getMessage());
            Map<String, Object> fallback = buildFallbackReport(qnaHistory);
            interview.setFinalReport(fallback);
            interview.setOverallScore(0);
            interviewRepository.save(interview);
            return fallback;
        }
    }

    public Map<String, Object> evaluateAnswer(String question, String answer) {
        String prompt = """
                You are a calibrated technical interviewer evaluating a single interview response.
                Apply the fixed rubric below strictly and consistently.

                %s
                Question asked: "%s"
                Candidate's response: "%s"

                Return ONLY JSON matching the schema with:
                - `score` (0-100)
                - `metrics` (`communication`, `technical_depth`, `correctness`, `confidence`, `overall`, each 0-100)
                - `strengths` (specific strengths)
                - `weaknesses` (specific gaps or inaccuracies)
                - `improvements` (actionable next steps)
                - `ideal_answer_summary` (concise 2-3 sentence summary of an exemplary answer)"""
                .formatted(
                        EvaluationRubric.FIXED_RUBRIC_PROMPT,
                        defaultIfBlank(question, ""),
                        defaultIfBlank(answer, "")
                );

        Map<String, Object> raw = aiService.callJson(
                prompt,
                EvaluationRubric.singleAnswerEvaluationSchema(),
                EvaluationRubric::isValidSingleEvaluation
        );
        return EvaluationRubric.normalizeSingleEvaluation(raw);
    }

    public Interview saveInterview(SubmitInterviewRequest req) {
        String username = defaultIfBlank(req.username(), "Anonymous");
        int score = req.overallScore() != null ? EvaluationRubric.clampScore(req.overallScore()) : 0;
        Interview interview = new Interview(username, req.techStack(), score, req.qnaHistory(), req.finalReport());
        return interviewRepository.save(interview);
    }

    public List<Interview> getHistory(String username) {
        return interviewRepository.findByUsernameOrderByDateDesc(username);
    }

    @SuppressWarnings("unchecked")
    private void mergeQuestionFeedbackIntoHistory(List<Map<String, Object>> qnaHistory, Map<String, Object> report) {
        if (!(report.get("question_feedback") instanceof List<?> feedbackList)) {
            return;
        }
        for (int i = 0; i < qnaHistory.size() && i < feedbackList.size(); i++) {
            if (feedbackList.get(i) instanceof Map<?, ?> fbRaw) {
                Map<String, Object> fb = new HashMap<>((Map<String, Object>) fbRaw);
                Map<String, Object> qnaItem = qnaHistory.get(i);
                qnaItem.put("score", EvaluationRubric.clampScore(fb.get("score")));
                qnaItem.put("feedback", fb);
            }
        }
    }

    private List<Map<String, Object>> copyQnaHistory(List<Map<String, Object>> input) {
        List<Map<String, Object>> copy = new ArrayList<>();
        if (input != null) {
            for (Map<String, Object> item : input) {
                if (item != null) {
                    copy.add(new HashMap<>(item));
                }
            }
        }
        return copy;
    }

    private Map<String, Object> buildFallbackReport(List<Map<String, Object>> qnaHistory) {
        Map<String, Object> metrics = new HashMap<>();
        metrics.put("communication", 0);
        metrics.put("technical_depth", 0);
        metrics.put("technical", 0);
        metrics.put("correctness", 0);
        metrics.put("confidence", 0);
        metrics.put("overall", 0);

        List<Map<String, Object>> qFeedback = new ArrayList<>();
        for (Map<String, Object> item : qnaHistory) {
            Map<String, Object> entry = new HashMap<>();
            entry.put("question", String.valueOf(item.getOrDefault("question", "")));
            entry.put("score", 0);
            entry.put("strengths", List.of());
            entry.put("weaknesses", List.of("AI evaluation unavailable at submission time."));
            entry.put("ideal_answer_summary", "Retry evaluation once the AI service is reachable.");
            qFeedback.add(entry);
        }

        Map<String, Object> fallback = new HashMap<>();
        fallback.put("overall_score", 0);
        fallback.put("metrics", metrics);
        fallback.put("section_analysis", List.of(Map.of(
                "section_name", "Technical",
                "score", 0,
                "comments", "Final report could not be generated because the AI service is currently unavailable."
        )));
        fallback.put("question_feedback", qFeedback);
        fallback.put("weak_areas", List.of("AI service unavailable. Detailed analysis could not be generated."));
        fallback.put("improvement_plan", List.of("Verify AI API key configuration and submit again."));
        fallback.put("personalized_tips", List.of("The AI service encountered an issue generating your macro analysis."));
        fallback.put("degraded", true);
        fallback.put("degraded_reason", "AI evaluation is temporarily unavailable. Your answers are saved; please retry analysis shortly.");
        return fallback;
    }

    private Optional<BankQuestion> pickFallbackBankQuestion(String primaryTrack, List<String> history) {
        List<String> categories = List.of("backend", "mern", "java", "data_analyst");
        for (String category : categories) {
            Optional<BankQuestion> candidate = questionBankService.pickQuestion(category, history);
            if (candidate.isPresent()) {
                return candidate;
            }
        }
        return questionBankService.pickQuestion(primaryTrack, history);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            return "[]";
        }
    }

    private String defaultIfBlank(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }
}
