package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.model.Interview;
import com.mockmitra.model.Question;
import com.mockmitra.model.User;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.repository.QuestionRepository;
import com.mockmitra.repository.UserRepository;
import com.mockmitra.service.AiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Integration tests backed by a real MongoDB container via Testcontainers.
 * Automatically skipped on hosts without a running Docker daemon.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestPropertySource(properties = {
        "spring.data.mongodb.auto-index-creation=true",
        "app.rate-limit.requests-per-minute=200"
})
class MongoDbIntegrationTests {

    @Container
    @ServiceConnection
    static final MongoDBContainer mongo = new MongoDBContainer(DockerImageName.parse("mongo:7.0"));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private InterviewRepository interviewRepository;

    @Autowired
    private QuestionRepository questionRepository;

    @MockitoBean
    private AiService aiService;

    @BeforeEach
    void cleanDatabase() {
        interviewRepository.deleteAll();
        questionRepository.deleteAll();
        userRepository.deleteAll();
    }

    @Test
    void repositoriesPersistQueryAndEnforceUniqueEmailIndex() {
        User alice = userRepository.save(new User("Alice", "alice@example.com", "hashed-secret"));
        assertNotNull(alice.getId());
        assertTrue(userRepository.existsByEmail("alice@example.com"));
        assertEquals("Alice", userRepository.findByEmail("alice@example.com").orElseThrow().getUsername());

        assertThrows(DuplicateKeyException.class, () ->
                userRepository.save(new User("AliceClone", "alice@example.com", "other-hash")));

        Interview older = new Interview("Alice", "java", 72, List.of(), Map.of("overall_score", 72));
        older.setDate(Instant.now().minusSeconds(3600));
        Interview newer = new Interview("Alice", "mern", 88, List.of(), Map.of("overall_score", 88));
        newer.setDate(Instant.now());
        Interview bobSession = new Interview("Bob", "java", 65, List.of(), Map.of("overall_score", 65));
        interviewRepository.saveAll(List.of(older, newer, bobSession));

        List<Interview> aliceHistory = interviewRepository.findByUsernameOrderByDateDesc("Alice");
        assertEquals(2, aliceHistory.size());
        assertEquals("mern", aliceHistory.get(0).getTechStack());
        assertEquals("java", aliceHistory.get(1).getTechStack());

        questionRepository.saveAll(List.of(
                new Question("Explain JVM GC roots", "Java", "Medium", "Technical"),
                new Question("Explain React fiber", "MERN", "Hard", "Deep Dive")
        ));
        List<Question> javaQuestions = questionRepository.findByTechStackIgnoreCase("java");
        assertEquals(1, javaQuestions.size());
        assertEquals("Explain JVM GC roots", javaQuestions.get(0).getQuestion());
    }

    @Test
    void fullAuthSubmitHistoryAnalyticsAndCrossUserIsolationFlow() throws Exception {
        // 1. Register Alice and Bob
        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Alice",
                                "email", "alice@mockmitra.test",
                                "password", "StrongPass!123"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.msg").value("Registration successful"));

        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Bob",
                                "email", "bob@mockmitra.test",
                                "password", "StrongPass!456"
                        ))))
                .andExpect(status().isOk());

        // Duplicate email registration must fail
        mockMvc.perform(post("/users/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "username", "Alice",
                                "email", "ALICE@mockmitra.test",
                                "password", "StrongPass!123"
                        ))))
                .andExpect(status().isBadRequest());

        // 2. Login both users to obtain JWTs
        MvcResult aliceLogin = mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "alice@mockmitra.test",
                                "password", "StrongPass!123"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andReturn();
        String aliceToken = objectMapper.readTree(aliceLogin.getResponse().getContentAsString()).get("token").asText();

        MvcResult bobLogin = mockMvc.perform(post("/users/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "email", "bob@mockmitra.test",
                                "password", "StrongPass!456"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        String bobToken = objectMapper.readTree(bobLogin.getResponse().getContentAsString()).get("token").asText();

        // 3. Submit and analyze interview as Alice -> persists into MongoDB under Alice
        Map<String, Object> aiReport = Map.of(
                "overall_score", 84,
                "metrics", Map.of(
                        "communication", 85,
                        "technical_depth", 86,
                        "correctness", 84,
                        "confidence", 82,
                        "overall", 84
                ),
                "section_analysis", List.of(
                        Map.of("section_name", "Technical", "score", 84, "comments", "Accurate HashMap explanation.")
                ),
                "question_feedback", List.of(Map.of(
                        "question", "How does HashMap handle collisions in Java?",
                        "score", 84,
                        "evidence_quote", "uses buckets with equals and hashCode",
                        "strengths", List.of("Explained buckets and collision resolution"),
                        "weaknesses", List.of("Could mention treeify threshold"),
                        "ideal_answer_summary", "Uses array buckets indexed by hashCode and equals, balanced to a red-black tree above 8."
                )),
                "weak_areas", List.of("Treeification threshold"),
                "improvement_plan", List.of("Review Java 8 HashMap tree bin threshold"),
                "personalized_tips", List.of("Include complexity bounds")
        );
        when(aiService.callJson(anyString(), any(), any())).thenReturn(aiReport);

        mockMvc.perform(post("/api/interview/submit-and-analyze")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "techStack", "java",
                                "qnaHistory", List.of(Map.of(
                                        "question", "How does HashMap handle collisions in Java?",
                                        "answer", "HashMap uses buckets with equals and hashCode to resolve collisions."
                                ))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overall_score").value(84))
                .andExpect(jsonPath("$.interview_id").isNotEmpty());

        List<Interview> stored = interviewRepository.findByUsernameOrderByDateDesc("Alice");
        assertEquals(1, stored.size());
        String interviewId = stored.get(0).getId();

        // 4. Alice fetches her own history, analytics, and PDF report from MongoDB
        mockMvc.perform(get("/api/interview/history/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].techStack").value("java"))
                .andExpect(jsonPath("$[0].overallScore").value(84));

        mockMvc.perform(get("/api/analytics/me")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("Alice"))
                .andExpect(jsonPath("$.summary.totalSessions").value(1))
                .andExpect(jsonPath("$.summary.averageScore").value(84));

        mockMvc.perform(get("/api/interview/" + interviewId + "/report.pdf")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", MediaType.APPLICATION_PDF_VALUE));

        // 5. Bob cannot access Alice's history, analytics, or PDF report
        mockMvc.perform(get("/api/interview/history/Alice")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/analytics/Alice")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/interview/" + interviewId + "/report.pdf")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isForbidden());
    }
}
