package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.model.Interview;
import com.mockmitra.model.InterviewDtos.GenerateQuestionRequest;
import com.mockmitra.model.InterviewDtos.SubmitInterviewRequest;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.service.AiService;
import com.mockmitra.service.AiUnavailableException;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.QuestionBankService;
import com.mockmitra.service.ResumeService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InterviewServiceTest {

    @Mock
    private AiService aiService;

    @Mock
    private InterviewRepository interviewRepository;

    private InterviewService interviewService;

    @BeforeEach
    void setUp() {
        QuestionBankService bankService = new QuestionBankService(new ObjectMapper());
        bankService.loadQuestionBank();
        interviewService = new InterviewService(bankService, aiService, interviewRepository, new ObjectMapper());
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitAndAnalyzeUsesFixedRubricClampsScoresAndMergesPerQuestionFeedback() {
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> {
            Interview i = inv.getArgument(0);
            if (i.getId() == null) {
                i.setId("int-1");
            }
            return i;
        });

        Map<String, Object> rawReport = Map.of(
                "overall_score", 104,
                "metrics", Map.of(
                        "communication", 88,
                        "technical_depth", 84,
                        "correctness", 91,
                        "confidence", 85,
                        "overall", 104
                ),
                "section_analysis", List.of(Map.of("section_name", "Technical", "score", 88, "comments", "Solid.")),
                "question_feedback", List.of(Map.of(
                        "question", "What is JVM?",
                        "score", 86,
                        "evidence_quote", "Executes Java bytecode.",
                        "strengths", List.of("Accurate bytecode explanation"),
                        "weaknesses", List.of("Missed JIT compilation"),
                        "ideal_answer_summary", "The JVM loads, verifies, and executes Java bytecode using JIT compilation and GC."
                )),
                "weak_areas", List.of("JIT internals"),
                "improvement_plan", List.of("Review HotSpot JIT phases"),
                "personalized_tips", List.of("Mention GC generations")
        );
        when(aiService.callJson(anyString(), any(), any())).thenReturn(rawReport);

        SubmitInterviewRequest request = new SubmitInterviewRequest(
                "Sanket",
                "java",
                List.of(Map.of("question", "What is JVM?", "answer", "Executes Java bytecode.")),
                null,
                null
        );

        Map<String, Object> result = interviewService.submitAndAnalyze("Sanket", request);

        assertEquals(100, result.get("overall_score"));
        assertEquals(false, result.get("degraded"));
        Map<String, Object> metrics = (Map<String, Object>) result.get("metrics");
        assertEquals(84, metrics.get("technical_depth"));
        assertEquals(84, metrics.get("technical"));
        assertEquals(91, metrics.get("correctness"));

        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(aiService).callJson(promptCaptor.capture(), any(), any());
        assertTrue(promptCaptor.getValue().contains("FIXED SCORING RUBRIC"));

        ArgumentCaptor<Interview> savedCaptor = ArgumentCaptor.forClass(Interview.class);
        verify(interviewRepository, times(2)).save(savedCaptor.capture());
        Interview finalSaved = savedCaptor.getAllValues().get(1);
        assertEquals(100, finalSaved.getOverallScore());
        assertEquals(86, finalSaved.getQnaHistory().get(0).get("score"));
        assertNotNull(finalSaved.getQnaHistory().get(0).get("feedback"));
    }

    @Test
    void evaluateAnswerReturnsNormalizedRubricMetricsAndSummary() {
        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "score", 78,
                "metrics", Map.of(
                        "communication", 80,
                        "technical_depth", 75,
                        "correctness", 82,
                        "confidence", 76,
                        "overall", 78
                ),
                "strengths", List.of("Clear explanation"),
                "weaknesses", List.of("Missing example"),
                "improvements", List.of("Add a code sample"),
                "evidence_quote", "Stateless HTTP APIs.",
                "ideal_answer_summary", "Concise summary."
        ));

        Map<String, Object> eval = interviewService.evaluateAnswer("What is REST?", "Stateless HTTP APIs.");
        assertEquals(78, eval.get("score"));
        assertEquals("Concise summary.", eval.get("ideal_answer_summary"));
        assertEquals("Concise summary.", eval.get("ideal_answer"));
    }

    @Test
    void submitAndAnalyzeFallsBackSafelyOnAiFailure() {
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));
        when(aiService.callJson(anyString(), any(), any())).thenThrow(new IllegalStateException("AI down"));

        SubmitInterviewRequest request = new SubmitInterviewRequest(
                "Sanket",
                "java",
                List.of(Map.of("question", "What is JVM?", "answer", "Virtual machine.")),
                null,
                null
        );

        Map<String, Object> result = interviewService.submitAndAnalyze("Sanket", request);
        assertEquals(0, result.get("overall_score"));
        assertEquals(true, result.get("degraded"));
        assertNotNull(result.get("degraded_reason"));
        assertInstanceOf(List.class, result.get("question_feedback"));
    }

    @Test
    void generateQuestionFallsBackToCuratedBankWhenAiIsUnavailable() {
        when(aiService.callJson(anyString(), any(), any()))
                .thenThrow(new AiUnavailableException("All AI providers unavailable"));

        GenerateQuestionRequest request = new GenerateQuestionRequest(
                "Rust Systems",
                "Technical",
                "Medium",
                List.of(),
                null
        );

        Map<String, Object> result = interviewService.generateQuestion(request);
        assertEquals(true, result.get("degraded"));
        assertEquals("curated-bank-fallback", result.get("source"));
        assertNotNull(result.get("question"));
        assertFalse(String.valueOf(result.get("question")).isBlank());
    }

    @Test
    void generateQuestionForResumeMixesPersonalizedAndTrackQuestions() {
        Map<String, Object> resumeContext = Map.of(
                "hasResume", true,
                "fileName", "candidate.pdf",
                "targetTrack", "java",
                "skills", List.of("Java", "Spring Boot", "Redis"),
                "projects", List.of(Map.of(
                        "name", "Distributed Ledger Service",
                        "summary", "Built idempotent settlement workers with Kafka and Redis.",
                        "tech_stack", List.of("Java", "Kafka", "Redis")
                )),
                "experienceSummary", "2 years backend systems."
        );

        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "section", "Technical",
                "difficulty", "Medium",
                "question", "How did you enforce idempotency in Distributed Ledger Service using Redis?"
        ));

        // Slot 0: Resume personalized question referencing candidate project
        Map<String, Object> q0 = interviewService.generateQuestion(new GenerateQuestionRequest(
                "resume", "Technical", "Medium", List.of(), null, "java", resumeContext
        ));
        assertEquals("resume-personalized", q0.get("source"));
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        verify(aiService).callJson(promptCaptor.capture(), any(), any());
        assertTrue(promptCaptor.getValue().contains("Distributed Ledger Service"));
        assertTrue(promptCaptor.getValue().contains("Redis"));

        // Slot 2 (every 3rd question): mixes in track question from QuestionBankService
        Map<String, Object> q2 = interviewService.generateQuestion(new GenerateQuestionRequest(
                "resume", "Technical", "Medium", List.of("Q1", "Q2"), null, "java", resumeContext
        ));
        assertEquals("resume-track-mix", q2.get("source"));
        assertNotNull(q2.get("question"));
    }

    @Test
    void submitAndAnalyzePurgesServerSideResumeProfileWhenFinished() {
        QuestionBankService bankService = new QuestionBankService(new ObjectMapper());
        bankService.loadQuestionBank();
        ResumeService resumeService = mock(ResumeService.class);
        InterviewService svc = new InterviewService(bankService, aiService, interviewRepository, new ObjectMapper(), resumeService, true);

        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));
        when(aiService.callJson(anyString(), any(), any())).thenThrow(new AiUnavailableException("down"));

        svc.submitAndAnalyze("Alice", new SubmitInterviewRequest(
                "Alice",
                "resume",
                List.of(Map.of("question", "Tell me about your project", "answer", "Built API gateway.")),
                null,
                null
        ));

        verify(resumeService).deleteProfile("Alice");
    }

    @Test
    @SuppressWarnings("unchecked")
    void submitAndAnalyzeAttachesCodingReviewAndSectionWhenCodingSubmissionPresent() {
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> baseReport = Map.of(
                "overall_score", 84,
                "metrics", Map.of(
                        "communication", 82,
                        "technical_depth", 85,
                        "correctness", 86,
                        "confidence", 83,
                        "overall", 84
                ),
                "section_analysis", List.of(Map.of("section_name", "Technical", "score", 84, "comments", "Good")),
                "question_feedback", List.of(Map.of(
                        "question", "Explain hashing.",
                        "score", 84,
                        "evidence_quote", "Key to bucket mapping.",
                        "strengths", List.of("Clear"),
                        "weaknesses", List.of("Brief"),
                        "ideal_answer_summary", "Hashes map keys in O(1) average."
                )),
                "weak_areas", List.of(),
                "improvement_plan", List.of(),
                "personalized_tips", List.of()
        );
        Map<String, Object> codingReview = Map.of(
                "code_correctness", 100,
                "approach_quality", 92,
                "style_score", 89,
                "time_complexity", "O(n)",
                "space_complexity", "O(n)",
                "complexity_review", "Uses hash map for linear-time solution.",
                "style_feedback", List.of("Clean modular function."),
                "strengths", List.of("Handles negative values cleanly."),
                "improvements", List.of("Guard empty stdin."),
                "review_summary", "All test cases passed with O(n) complexity."
        );
        when(aiService.callJson(anyString(), any(), any())).thenReturn(baseReport, codingReview);

        SubmitInterviewRequest request = new SubmitInterviewRequest(
                "Sanket",
                "mern",
                List.of(Map.of("question", "Explain hashing.", "answer", "Key to bucket mapping.")),
                null,
                null,
                Map.of(
                        "problemId", "mern-two-sum",
                        "problemTitle", "Two Sum Indices",
                        "language", "javascript",
                        "sourceCode", "function solve() {}",
                        "passedCount", 3,
                        "totalCount", 3,
                        "avgRuntimeMs", 14
                )
        );

        Map<String, Object> result = interviewService.submitAndAnalyze("Sanket", request);
        assertNotNull(result.get("coding_review"));
        Map<String, Object> cr = (Map<String, Object>) result.get("coding_review");
        assertEquals(100, cr.get("code_correctness"));
        assertEquals(92, cr.get("approach_quality"));
        assertEquals("O(n)", cr.get("time_complexity"));
        assertEquals(3, cr.get("passed_tests"));
        assertEquals(14L, cr.get("avg_runtime_ms"));

        List<Map<String, Object>> sections = (List<Map<String, Object>>) result.get("section_analysis");
        assertTrue(sections.stream().anyMatch(s -> "Coding Round".equals(s.get("section_name"))));
    }
}
