package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.config.SecurityConfig;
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
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.QuestionBankService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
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
        QuestionBankService.class
})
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
        mockMvc.perform(get("/api/interview/history/Sanket"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").exists());
    }

    @Test
    void interviewHistorySerializesUnderscoreIdWithValidJwt() throws Exception {
        String token = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        Interview interview = new Interview("Sanket", "java", 88, List.of(), Map.of("overall_score", 88));
        interview.setId("674f00000000000000000001");

        when(interviewRepository.findByUsernameOrderByDateDesc("Sanket")).thenReturn(List.of(interview));

        mockMvc.perform(get("/api/interview/history/Sanket")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]._id").value("674f00000000000000000001"))
                .andExpect(jsonPath("$[0].overallScore").value(88));
    }

    @Test
    void submitAndAnalyzeSavesReportWithValidJwt() throws Exception {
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
                "metrics", Map.of("communication", 82, "technical", 88, "confidence", 85, "overall", 85),
                "section_analysis", List.of(Map.of("section_name", "Technical", "score", 88, "comments", "Solid depth.")),
                "weak_areas", List.of("Concurrency edge cases"),
                "improvement_plan", List.of("Review Java Memory Model"),
                "personalized_tips", List.of("Give concrete metrics in answers")
        );
        when(aiService.callJson(anyString())).thenReturn(aiReport);

        mockMvc.perform(post("/api/interview/submit-and-analyze")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Sanket",
                                "techStack", "java",
                                "qnaHistory", List.of(Map.of("question", "What is JVM?", "answer", "Java Virtual Machine"))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overall_score").value(85))
                .andExpect(jsonPath("$.metrics.technical").value(88));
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
}
