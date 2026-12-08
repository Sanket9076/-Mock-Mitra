package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.config.RateLimitInterceptor;
import com.mockmitra.config.SecurityConfig;
import com.mockmitra.config.WebMvcConfig;
import com.mockmitra.controller.CodingController;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.security.JwtAuthenticationFilter;
import com.mockmitra.security.JwtService;
import com.mockmitra.service.AiService;
import com.mockmitra.service.CodingProblemService;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.Judge0Service;
import com.mockmitra.service.Judge0UnavailableException;
import com.mockmitra.service.QuestionBankService;
import com.mockmitra.service.RateLimitService;
import com.mockmitra.service.ResumeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.web.client.match.MockRestRequestMatchers;

class Judge0ServiceTest {

    private CodingProblemService loadedProblemService() {
        CodingProblemService service = new CodingProblemService(new ObjectMapper());
        service.loadProblems();
        return service;
    }

    @Test
    void loadsCuratedProblemsPerTrackAndRedactsHiddenTestInputs() {
        CodingProblemService service = loadedProblemService();
        List<Map<String, Object>> mern = service.getProblemsForTrack("mern");
        assertTrue(mern.size() >= 2);
        List<Map<String, Object>> testCases = (List<Map<String, Object>>) mern.get(0).get("testCases");
        assertEquals(3, testCases.size());
        assertEquals("[Hidden test case]", testCases.get(2).get("stdin"));
        assertEquals("[Hidden]", testCases.get(2).get("expectedOutput"));

        assertFalse(service.getProblemsForTrack("node").isEmpty());
        assertFalse(service.getProblemsForTrack("java").isEmpty());
        assertFalse(service.getProblemsForTrack("data-analyst").isEmpty());
        assertTrue(service.getProblemsForTrack("all").size() >= 8);
    }

    @Test
    @SuppressWarnings("unchecked")
    void executesTestCasesViaJudge0WithHeadersAndComputesPassRateAndRuntime() {
        CodingProblemService problemService = loadedProblemService();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://judge0.example.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        Judge0Service judge0 = new Judge0Service(
                builder.build(),
                problemService,
                "secret-rapid-key",
                "judge0-ce.p.rapidapi.com"
        );

        server.expect(requestTo("https://judge0.example.com/submissions?base64_encoded=false&wait=true"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("X-RapidAPI-Key", "secret-rapid-key"))
                .andExpect(header("X-RapidAPI-Host", "judge0-ce.p.rapidapi.com"))
                .andExpect(MockRestRequestMatchers.content().string(containsString("\"language_id\":63")))
                .andRespond(withSuccess("{\"status\":{\"id\":3,\"description\":\"Accepted\"},\"stdout\":\"0 1\\n\",\"time\":\"0.012\",\"memory\":1024}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://judge0.example.com/submissions?base64_encoded=false&wait=true"))
                .andRespond(withSuccess("{\"status\":{\"id\":4,\"description\":\"Wrong Answer\"},\"stdout\":\"0 0\",\"time\":\"0.018\",\"memory\":1024}", MediaType.APPLICATION_JSON));

        server.expect(requestTo("https://judge0.example.com/submissions?base64_encoded=false&wait=true"))
                .andRespond(withSuccess("{\"status\":{\"id\":3,\"description\":\"Accepted\"},\"stdout\":\"0 2\",\"time\":\"0.015\",\"memory\":1024}", MediaType.APPLICATION_JSON));

        Map<String, Object> result = judge0.executeSubmission("mern-two-sum", "javascript", "console.log('hi');");

        assertEquals(2, result.get("passedCount"));
        assertEquals(3, result.get("totalCount"));
        assertEquals(false, result.get("allPassed"));
        assertEquals(15L, result.get("avgRuntimeMs"));

        List<Map<String, Object>> rows = (List<Map<String, Object>>) result.get("testResults");
        assertEquals(true, rows.get(0).get("passed"));
        assertEquals(false, rows.get(1).get("passed"));
        assertEquals(true, rows.get(2).get("passed"));
        server.verify();
    }

    @Test
    void throwsJudge0UnavailableWhenSandboxReturns503() {
        CodingProblemService problemService = loadedProblemService();
        RestClient.Builder builder = RestClient.builder().baseUrl("https://judge0.example.com");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        Judge0Service judge0 = new Judge0Service(builder.build(), problemService, "", "");
        server.expect(times(1), requestTo("https://judge0.example.com/submissions?base64_encoded=false&wait=true"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(Judge0UnavailableException.class,
                () -> judge0.executeSubmission("mern-two-sum", "python", "print('0 1')"));
        server.verify();
    }
}

@WebMvcTest(CodingController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        CodingProblemService.class,
        InterviewService.class,
        QuestionBankService.class,
        ResumeService.class,
        RateLimitService.class,
        RateLimitInterceptor.class,
        WebMvcConfig.class
})
@TestPropertySource(properties = "app.rate-limit.requests-per-minute=100")
class CodingControllerApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private Judge0Service judge0Service;

    @MockitoBean
    private AiService aiService;

    @MockitoBean
    private InterviewRepository interviewRepository;

    @Test
    void codingEndpointsRequireJwtServeProblemsAndExecuteViaJudge0() throws Exception {
        mockMvc.perform(get("/api/coding/problems").param("track", "java"))
                .andExpect(status().isUnauthorized());

        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");

        mockMvc.perform(get("/api/coding/problems")
                        .param("track", "java")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].track").value("java"))
                .andExpect(jsonPath("$[0].starterCode.java").isNotEmpty());

        when(judge0Service.executeSubmission(anyString(), anyString(), anyString())).thenReturn(Map.of(
                "problemId", "java-balanced-brackets",
                "problemTitle", "Balanced Expression Validator",
                "language", "java",
                "passedCount", 3,
                "totalCount", 3,
                "allPassed", true,
                "avgRuntimeMs", 24,
                "testResults", List.of(Map.of("testCaseId", 1, "passed", true, "runtimeMs", 24))
        ));

        mockMvc.perform(post("/api/coding/run")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "problemId", "java-balanced-brackets",
                                "language", "java",
                                "sourceCode", "public class Main {}"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.passedCount").value(3))
                .andExpect(jsonPath("$.allPassed").value(true));

        when(judge0Service.executeSubmission(anyString(), anyString(), anyString()))
                .thenThrow(new Judge0UnavailableException("Judge0 sandbox offline"));

        mockMvc.perform(post("/api/coding/run")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "problemId", "java-balanced-brackets",
                                "language", "java",
                                "sourceCode", "public class Main {}"
                        ))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error").value("Judge0 sandbox offline"));
    }

    @Test
    void codingReviewReturnsAiComplexityAndStyleAssessment() throws Exception {
        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "code_correctness", 95,
                "approach_quality", 90,
                "style_score", 88,
                "time_complexity", "O(n)",
                "space_complexity", "O(n)",
                "complexity_review", "Single pass hash map achieves optimal linear time.",
                "style_feedback", List.of("Clear variable naming."),
                "strengths", List.of("Optimal O(n) lookup."),
                "improvements", List.of("Add input validation."),
                "review_summary", "Strong optimal solution."
        ));

        mockMvc.perform(post("/api/coding/review")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "problemTitle", "Two Sum Indices",
                                "language", "javascript",
                                "sourceCode", "function solve() {}",
                                "passedCount", 3,
                                "totalCount", 3,
                                "avgRuntimeMs", 15
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code_correctness").value(95))
                .andExpect(jsonPath("$.approach_quality").value(90))
                .andExpect(jsonPath("$.time_complexity").value("O(n)"))
                .andExpect(jsonPath("$.style_feedback[0]").value("Clear variable naming."));
    }
}
