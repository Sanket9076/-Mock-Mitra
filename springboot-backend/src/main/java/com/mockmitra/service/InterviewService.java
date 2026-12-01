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
            return aiService.callJson(prompt);
        } catch (Exception e) {
            log.warn("AI question generation failed, using fallback: {}", e.getMessage());
            Map<String, Object> fallback = new HashMap<>();
            fallback.put("section", section);
            fallback.put("difficulty", difficulty);
            fallback.put("question", "Describe a complex architectural challenge you solved using " + techStack + ".");
            return fallback;
        }
    }

    public Map<String, Object> submitAndAnalyze(SubmitInterviewRequest req) {
        String username = defaultIfBlank(req.username(), "Anonymous");
        String techStack = defaultIfBlank(req.techStack(), "General");
        List<Map<String, Object>> qnaHistory = req.qnaHistory() != null ? req.qnaHistory() : List.of();

        Interview interview = new Interview(username, techStack, 0, qnaHistory, null);
        interview = interviewRepository.save(interview);

        String prompt = """
                ### ROLE: THE MOCK MITRA TECHNICAL STRATEGIST
                You are an elite, high-rigor Technical Interviewer. Evaluate this entire interview history based on pure logic, technical depth, and correctness.

                ### INTERVIEW HISTORY (QUESTIONS & ANSWERS):
                %s

                ### EVALUATION LOGIC:
                1. THE FLUFF FILTER: Ignore polite filler phrases. Only analyze technical content. Penalize factual errors strictly.
                2. MACRO EVALUATION: Evaluate architectural reasoning, clarity, and accuracy.
                3. SCORING: Provide strict scores from 0 to 100 for communication, technical, confidence, and overall. Unanswered or timed-out questions count as 0.

                ### OUTPUT FORMAT (MANDATORY JSON ONLY):
                {
                  "overall_score": 0,
                  "metrics": { "communication": 0, "technical": 0, "confidence": 0, "overall": 0 },
                  "section_analysis": [
                    { "section_name": "Technical", "score": 0, "comments": "Provide a blunt, 2-sentence technical critique of their technical answers." },
                    { "section_name": "Behavioral", "score": 0, "comments": "Critique on communication and clarity." }
                  ],
                  "weak_areas": ["List gap 1", "List gap 2"],
                  "improvement_plan": ["Action 1", "Action 2"],
                  "personalized_tips": ["Tip 1", "Tip 2"]
                }""".formatted(toJson(qnaHistory));

        try {
            Map<String, Object> report = aiService.callJson(prompt);
            int overallScore = extractScore(report.get("overall_score"));
            interview.setFinalReport(report);
            interview.setOverallScore(overallScore);
            interviewRepository.save(interview);
            return report;
        } catch (Exception e) {
            log.error("Final report generation failed: {}", e.getMessage());
            Map<String, Object> fallback = buildFallbackReport();
            interview.setFinalReport(fallback);
            interview.setOverallScore(0);
            interviewRepository.save(interview);
            return fallback;
        }
    }

    public Map<String, Object> evaluateAnswer(String question, String answer) {
        String prompt = """
                You are an expert technical interviewer evaluating a candidate's response.
                Question asked: "%s"
                Candidate's response: "%s"

                Return ONLY JSON matching this schema (score 0 to 100):
                {
                  "score": 0,
                  "strengths": ["list of strengths"],
                  "weaknesses": ["specific technical or clarity gaps"],
                  "improvements": ["actionable advice"],
                  "ideal_answer": "Concise example of a 100/100 response"
                }""".formatted(defaultIfBlank(question, ""), defaultIfBlank(answer, ""));

        return aiService.callJson(prompt);
    }

    public Interview saveInterview(SubmitInterviewRequest req) {
        String username = defaultIfBlank(req.username(), "Anonymous");
        int score = req.overallScore() != null ? req.overallScore() : 0;
        Interview interview = new Interview(username, req.techStack(), score, req.qnaHistory(), req.finalReport());
        return interviewRepository.save(interview);
    }

    public List<Interview> getHistory(String username) {
        return interviewRepository.findByUsernameOrderByDateDesc(username);
    }

    private Map<String, Object> buildFallbackReport() {
        Map<String, Object> fallback = new HashMap<>();
        fallback.put("overall_score", 0);
        fallback.put("metrics", Map.of(
                "communication", 0,
                "technical", 0,
                "confidence", 0,
                "overall", 0
        ));
        fallback.put("section_analysis", List.of(Map.of(
                "section_name", "Technical",
                "score", 0,
                "comments", "Final report could not be generated because the AI service is currently unavailable."
        )));
        fallback.put("weak_areas", List.of("AI service unavailable. Detailed analysis could not be generated."));
        fallback.put("improvement_plan", List.of("Verify NVIDIA_API_KEY configuration and submit again."));
        fallback.put("personalized_tips", List.of("The AI service encountered an issue generating your macro analysis."));
        return fallback;
    }

    private int extractScore(Object value) {
        if (value instanceof Number num) {
            return Math.max(0, Math.min(100, num.intValue()));
        }
        return 0;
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
