package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.config.RateLimitInterceptor;
import com.mockmitra.config.SecurityConfig;
import com.mockmitra.config.WebMvcConfig;
import com.mockmitra.controller.BotController;
import com.mockmitra.controller.HealthController;
import com.mockmitra.controller.InterviewController;
import com.mockmitra.controller.QuestionController;
import com.mockmitra.controller.UserController;
import com.mockmitra.model.Interview;
import com.mockmitra.model.User;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.repository.QuestionRepository;
import com.mockmitra.repository.UserRepository;
import com.mockmitra.security.JwtAuthenticationFilter;
import com.mockmitra.security.JwtService;
import com.mockmitra.service.AiService;
import com.mockmitra.service.AiUnavailableException;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.PdfReportService;
import com.mockmitra.service.QuestionBankService;
import com.mockmitra.service.RateLimitService;
import com.mockmitra.service.ResumeService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest({
        UserController.class,
        BotController.class,
        InterviewController.class,
        QuestionController.class,
        HealthController.class
})
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        InterviewService.class,
        PdfReportService.class,
        QuestionBankService.class,
        RateLimitService.class,
        RateLimitInterceptor.class,
        WebMvcConfig.class,
        ResumeService.class
})
@TestPropertySource(properties = "app.rate-limit.requests-per-minute=100")
class InterviewApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private InterviewRepository interviewRepository;

    @MockitoBean
    private QuestionRepository questionRepository;

    @MockitoBean
    private AiService aiService;

    @Test
    void healthEndpointIsPublic() throws Exception {
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void registerAndLoginReturnExpectedPayload() throws Exception {
        when(userRepository.existsByEmail("sanket@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Sanket",
                                "email", "sanket@example.com",
                                "password", "password123"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("Registration successful"));

        User stored = new User("Sanket", "sanket@example.com", passwordEncoder.encode("password123"));
        stored.setId("u-1");
        when(userRepository.findByEmail("sanket@example.com")).thenReturn(Optional.of(stored));

        mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "sanket@example.com",
                                "password", "password123"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.username").value("Sanket"));
    }

    @Test
    void interviewEndpointsRequireJwt() throws Exception {
        mockMvc.perform(get("/api/interview/history/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").exists());
        mockMvc.perform(get("/api/interview/history/Sanket"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void interviewHistoryUsesPrincipalAndBlocksCrossUserAccessWith403() throws Exception {
        String sanketToken = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        String attackerToken = jwtService.generateToken("u-2", "Attacker", "attacker@example.com");
        Interview interview = new Interview("Sanket", "java", 88, List.of(), Map.of("overall_score", 88));
        interview.setId("674f00000000000000000001");

        when(interviewRepository.findByUsernameOrderByDateDesc("Sanket")).thenReturn(List.of(interview));

        mockMvc.perform(get("/api/interview/history/me")
                        .header("Authorization", "Bearer " + sanketToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]._id").value("674f00000000000000000001"))
                .andExpect(jsonPath("$[0].overallScore").value(88));

        mockMvc.perform(get("/api/interview/history/Sanket")
                        .header("Authorization", "Bearer " + sanketToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]._id").value("674f00000000000000000001"));

        mockMvc.perform(get("/api/interview/history/Sanket")
                        .header("Authorization", "Bearer " + attackerToken))
                .andExpect(status().isForbidden());
        verify(interviewRepository, never()).findByUsernameOrderByDateDesc("Attacker");
    }

    @Test
    void submitAndAnalyzeAndSaveRejectSpoofedUsernameAndUsePrincipalWhenOmitted() throws Exception {
        String attackerToken = jwtService.generateToken("u-2", "Attacker", "attacker@example.com");

        mockMvc.perform(post("/api/interview/save")
                        .header("Authorization", "Bearer " + attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Sanket",
                                "techStack", "java",
                                "overallScore", 95,
                                "qnaHistory", List.of()
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/interview/submit-and-analyze")
                        .header("Authorization", "Bearer " + attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Sanket",
                                "techStack", "java",
                                "qnaHistory", List.of(Map.of("question", "Q1", "answer", "A1"))
                        ))))
                .andExpect(status().isForbidden());

        verify(interviewRepository, never()).save(any(Interview.class));

        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> inv.getArgument(0));
        mockMvc.perform(post("/api/interview/save")
                        .header("Authorization", "Bearer " + attackerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "overallScore", 77,
                                "qnaHistory", List.of()
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("Interview history saved"));

        ArgumentCaptor<Interview> savedCaptor = ArgumentCaptor.forClass(Interview.class);
        verify(interviewRepository).save(savedCaptor.capture());
        assertEquals("Attacker", savedCaptor.getValue().getUsername());
    }

    @Test
    void submitAndAnalyzeSavesReportWithPerQuestionFeedback() throws Exception {
        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        when(interviewRepository.save(any(Interview.class))).thenAnswer(inv -> {
            Interview i = inv.getArgument(0);
            if (i.getId() == null) {
                i.setId("int-1");
            }
            return i;
        });

        Map<String, Object> aiReport = Map.of(
                "overall_score", 85,
                "metrics", Map.of(
                        "communication", 82,
                        "technical_depth", 88,
                        "correctness", 86,
                        "confidence", 84,
                        "overall", 85
                ),
                "section_analysis", List.of(Map.of("section_name", "Technical", "score", 88, "comments", "Solid depth.")),
                "question_feedback", List.of(Map.of(
                        "question", "What is JVM?",
                        "score", 85,
                        "evidence_quote", "Java Virtual Machine executes bytecode",
                        "strengths", List.of("Correct bytecode execution summary"),
                        "weaknesses", List.of("Did not explain JIT optimization"),
                        "ideal_answer_summary", "The JVM loads, verifies, and executes bytecode via interpreter and JIT compiler with managed GC."
                )),
                "weak_areas", List.of("Concurrency edge cases"),
                "improvement_plan", List.of("Review Java Memory Model"),
                "personalized_tips", List.of("Give concrete metrics in answers")
        );
        when(aiService.callJson(anyString(), any(), any())).thenReturn(aiReport);

        mockMvc.perform(post("/api/interview/submit-and-analyze")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Sanket",
                                "techStack", "java",
                                "qnaHistory", List.of(Map.of("question", "What is JVM?", "answer", "Java Virtual Machine executes bytecode"))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overall_score").value(85))
                .andExpect(jsonPath("$.metrics.technical_depth").value(88))
                .andExpect(jsonPath("$.metrics.correctness").value(86))
                .andExpect(jsonPath("$.question_feedback[0].score").value(85))
                .andExpect(jsonPath("$.question_feedback[0].ideal_answer_summary").isNotEmpty());
    }

    @Test
    void evaluateAnswerReturnsStructuredRubricWithValidJwt() throws Exception {
        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "score", 79,
                "metrics", Map.of(
                        "communication", 82,
                        "technical_depth", 76,
                        "correctness", 81,
                        "confidence", 77,
                        "overall", 79
                ),
                "strengths", List.of("Distinguished reference vs value equality"),
                "weaknesses", List.of("Omitted hashCode contract"),
                "improvements", List.of("Mention equals/hashCode contract"),
                "evidence_quote", "== checks references",
                "ideal_answer_summary", "== compares object references while equals() compares logical equality and must preserve the hashCode contract."
        ));

        mockMvc.perform(post("/api/interview/evaluate-answer")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "Explain == vs equals() in Java.",
                                "answer", "== checks references and equals compares values."
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value(79))
                .andExpect(jsonPath("$.metrics.correctness").value(81))
                .andExpect(jsonPath("$.strengths[0]").exists())
                .andExpect(jsonPath("$.weaknesses[0]").exists())
                .andExpect(jsonPath("$.ideal_answer_summary").isNotEmpty());
    }

    @Test
    void botChatIsPublicAndStripsPrefix() throws Exception {
        when(aiService.callText(anyString())).thenReturn("Assistant: Focus on time complexity first.");

        mockMvc.perform(post("/bot/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "Any tips?"))))
                .andExpect(status().isOk())
                .andExpect(content().string("Focus on time complexity first."));
    }

    @Test
    void evaluateAnswerReturns503JsonWhenAiIsUnavailable() throws Exception {
        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        when(aiService.callJson(anyString(), any(), any()))
                .thenThrow(new AiUnavailableException("All AI providers are currently unavailable."));

        mockMvc.perform(post("/api/interview/evaluate-answer")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "question", "What is CAP theorem?",
                                "answer", "Consistency, Availability, Partition tolerance."
                        ))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("All AI providers are currently unavailable."));
    }

    @Test
    void botChatReturns503FriendlyMessageWhenAiUnavailable() throws Exception {
        when(aiService.callText(anyString())).thenThrow(new AiUnavailableException("No provider"));

        mockMvc.perform(post("/bot/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "Hello"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string("AI assistant is temporarily busy or unavailable. Please try again in a moment."));
    }

    @Test
    void corsAllowsConfiguredOriginAndBlocksUntrustedOrigin() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/health")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"));

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options("/api/health")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void downloadReportPdfReturnsPdfForOwnerAndRejectsOtherUsers() throws Exception {
        Interview interview = new Interview(
                "Sanket",
                "java",
                85,
                List.of(Map.of("question", "What is JVM?", "answer", "Runs bytecode.")),
                Map.of(
                        "overall_score", 85,
                        "metrics", Map.of("communication", 82, "technical_depth", 86, "correctness", 88, "confidence", 84, "overall", 85),
                        "weak_areas", List.of("GC tuning"),
                        "improvement_plan", List.of("Practice G1GC flags"),
                        "question_feedback", List.of(Map.of("question", "What is JVM?", "score", 85, "ideal_answer_summary", "Executes Java bytecode."))
                )
        );
        interview.setId("int-99");
        Interview anonInterview = new Interview("Anonymous", "java", 50, List.of(), Map.of("overall_score", 50));
        anonInterview.setId("int-anon");
        when(interviewRepository.findById("int-99")).thenReturn(Optional.of(interview));
        when(interviewRepository.findById("int-anon")).thenReturn(Optional.of(anonInterview));
        when(interviewRepository.findById("missing")).thenReturn(Optional.empty());

        String ownerToken = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        String otherToken = jwtService.generateToken("u-2", "OtherUser", "other@example.com");

        byte[] pdfBytes = mockMvc.perform(get("/api/interview/int-99/report.pdf")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"mock-mitra-report-int-99.pdf\""))
                .andReturn()
                .getResponse()
                .getContentAsByteArray();

        String pdfHeader = new String(pdfBytes, 0, Math.min(8, pdfBytes.length));
        org.junit.jupiter.api.Assertions.assertTrue(pdfHeader.startsWith("%PDF-"));

        mockMvc.perform(get("/api/interview/int-99/report.pdf")
                        .header("Authorization", "Bearer " + otherToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/interview/int-anon/report.pdf")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/interview/int-99/report.pdf"))
                .andExpect(status().isUnauthorized());

        InterviewController controller = new InterviewController(
                new InterviewService(new QuestionBankService(objectMapper), aiService, interviewRepository, objectMapper),
                new PdfReportService()
        );
        ResponseStatusException nullAuthEx = assertThrows(
                ResponseStatusException.class,
                () -> controller.downloadReportPdf("int-99", null)
        );
        assertEquals(401, nullAuthEx.getStatusCode().value());

        mockMvc.perform(get("/api/interview/missing/report.pdf")
                        .header("Authorization", "Bearer " + ownerToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void registerRejectsDuplicateEmailAndLoginRejectsWrongPassword() throws Exception {
        when(userRepository.existsByEmail("dup@example.com")).thenReturn(true);

        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "DupUser",
                                "email", "dup@example.com",
                                "password", "password123"
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("User already exists with this email"));

        User stored = new User("Sanket", "sanket@example.com", passwordEncoder.encode("correctPass123"));
        stored.setId("u-1");
        when(userRepository.findByEmail("sanket@example.com")).thenReturn(Optional.of(stored));

        mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "sanket@example.com",
                                "password", "wrongPass"
                        ))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("Invalid Credentials"));
    }

    @Test
    void questionGetIsPublicAndAddRequiresAdminRole() throws Exception {
        when(questionRepository.findByTechStackIgnoreCase("java")).thenReturn(List.of());

        mockMvc.perform(get("/questions/get").param("techStack", "java"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/questions/add")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "question", "What is a Virtual Thread?"
                        ))))
                .andExpect(status().isUnauthorized());

        String userToken = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        mockMvc.perform(post("/questions/add")
                        .header("Authorization", "Bearer " + userToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "question", "What is a Virtual Thread?"
                        ))))
                .andExpect(status().isForbidden());

        String adminToken = jwtService.generateToken("admin-1", "Admin", "admin@example.com", "ADMIN");
        mockMvc.perform(post("/questions/add")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "question", "What is a Virtual Thread?"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("New Question has been Added"));
    }

    @Test
    void invalidJwtTokenIsRejectedOnProtectedInterviewEndpoints() throws Exception {
        mockMvc.perform(post("/api/interview/generate-question")
                        .header("Authorization", "Bearer invalid.jwt.token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "section", "Technical",
                                "difficulty", "Easy",
                                "history", List.of()
                        ))))
                .andExpect(status().isUnauthorized());
    }
}
