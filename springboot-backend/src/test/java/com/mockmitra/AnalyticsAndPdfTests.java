package com.mockmitra;

import com.mockmitra.config.RateLimitInterceptor;
import com.mockmitra.config.SecurityConfig;
import com.mockmitra.config.WebMvcConfig;
import com.mockmitra.controller.AnalyticsController;
import com.mockmitra.model.Interview;
import com.mockmitra.security.JwtAuthenticationFilter;
import com.mockmitra.security.JwtService;
import com.mockmitra.service.AnalyticsService;
import com.mockmitra.service.PdfReportService;
import com.mockmitra.service.RateLimitService;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.bson.Document;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class AnalyticsServiceTest {

    @Test
    @SuppressWarnings("unchecked")
    void aggregatesTrendsRadarWeakTopicsAndRecommendationsUsingMongoPipelines() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);

        Document trend1 = new Document(Map.of(
                "techStack", "java",
                "effectiveScore", 68,
                "communication", 70,
                "technicalDepth", 65,
                "correctness", 72,
                "confidence", 66,
                "date", Instant.parse("2026-12-01T10:00:00Z")
        ));
        Document trend2 = new Document(Map.of(
                "techStack", "mern",
                "effectiveScore", 84,
                "communication", 82,
                "technicalDepth", 86,
                "correctness", 85,
                "confidence", 80,
                "codingScore", 90,
                "date", Instant.parse("2026-12-05T10:00:00Z")
        ));

        Document radarDoc = new Document(Map.of(
                "communication", 76.0,
                "technicalDepth", 75.5,
                "correctness", 78.5,
                "confidence", 73.0,
                "coding", 90.0
        ));

        Document weak1 = new Document(Map.of("_id", "Distributed Transactions", "count", 2));
        Document weakIgnored = new Document(Map.of("_id", "AI service unavailable. Detailed analysis could not be generated.", "count", 1));

        Document track1 = new Document(Map.of("_id", "java", "sessions", 1, "avgScore", 68.0, "bestScore", 68));
        Document track2 = new Document(Map.of("_id", "mern", "sessions", 1, "avgScore", 84.0, "bestScore", 84));

        when(mongoTemplate.aggregate(any(Aggregation.class), eq("interviews"), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(trend1, trend2), new Document()))
                .thenReturn(new AggregationResults<>(List.of(radarDoc), new Document()))
                .thenReturn(new AggregationResults<>(List.of(weak1, weakIgnored), new Document()))
                .thenReturn(new AggregationResults<>(List.of(track1, track2), new Document()));

        AnalyticsService service = new AnalyticsService(mongoTemplate);
        Map<String, Object> result = service.getUserAnalytics("Sanket");

        verify(mongoTemplate, times(4)).aggregate(any(Aggregation.class), eq("interviews"), eq(Document.class));

        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertEquals(2, summary.get("totalSessions"));
        assertEquals(76, summary.get("averageScore"));
        assertEquals(84, summary.get("bestScore"));
        assertEquals(16, summary.get("latestDelta"));

        List<Map<String, Object>> radar = (List<Map<String, Object>>) result.get("skill_radar");
        assertEquals(5, radar.size());
        assertEquals(90, radar.get(4).get("score"));

        List<Map<String, Object>> weakTopics = (List<Map<String, Object>>) result.get("weak_topics");
        assertEquals(1, weakTopics.size());
        assertEquals("Distributed Transactions", weakTopics.get(0).get("topic"));

        List<Map<String, Object>> recs = (List<Map<String, Object>>) result.get("recommended_topics");
        assertFalse(recs.isEmpty());
        assertEquals("Distributed Transactions", recs.get(0).get("title"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void returnsEmptySafeAnalyticsWhenUserHasNoSessions() {
        MongoTemplate mongoTemplate = mock(MongoTemplate.class);
        when(mongoTemplate.aggregate(any(Aggregation.class), eq("interviews"), eq(Document.class)))
                .thenReturn(new AggregationResults<>(List.of(), new Document()));

        AnalyticsService service = new AnalyticsService(mongoTemplate);
        Map<String, Object> result = service.getUserAnalytics("NewUser");

        Map<String, Object> summary = (Map<String, Object>) result.get("summary");
        assertEquals(0, summary.get("totalSessions"));
        assertTrue(((List<?>) result.get("score_trends")).isEmpty());
        assertTrue(((List<?>) result.get("weak_topics")).isEmpty());
    }
}

class PdfReportServiceTest {

    @Test
    void generatesValidMultiSectionPdfReportAndHandlesUnicodePunctuation() throws Exception {
        Interview interview = new Interview(
                "Sanket",
                "mern",
                88,
                List.of(Map.of("question", "Explain event loop — Node.js?", "answer", "Single threaded phases → libuv.")),
                Map.of(
                        "overall_score", 88,
                        "metrics", Map.of(
                                "communication", 86,
                                "technical_depth", 89,
                                "correctness", 90,
                                "confidence", 85,
                                "overall", 88
                        ),
                        "coding_review", Map.ofEntries(
                                Map.entry("problem_title", "Two Sum Indices"),
                                Map.entry("language", "javascript"),
                                Map.entry("passed_tests", 3),
                                Map.entry("total_tests", 3),
                                Map.entry("avg_runtime_ms", 12),
                                Map.entry("code_correctness", 100),
                                Map.entry("approach_quality", 92),
                                Map.entry("style_score", 88),
                                Map.entry("time_complexity", "O(n)"),
                                Map.entry("space_complexity", "O(n)"),
                                Map.entry("review_summary", "Optimal linear solution.")
                        ),
                        "weak_areas", List.of("Microtask queue starvation"),
                        "improvement_plan", List.of("Review timers vs check phases"),
                        "question_feedback", List.of(Map.of(
                                "question", "Explain event loop — Node.js?",
                                "score", 88,
                                "ideal_answer_summary", "Mention timers, poll, check, and microtask queues."
                        ))
                )
        );
        interview.setId("session-123");

        PdfReportService service = new PdfReportService();
        byte[] pdfBytes = service.generateInterviewReportPdf(interview);
        assertTrue(pdfBytes.length > 500);

        try (PDDocument parsed = Loader.loadPDF(pdfBytes)) {
            String extracted = new PDFTextStripper().getText(parsed);
            assertTrue(extracted.contains("Mock Mitra - Technical Interview Report"));
            assertTrue(extracted.contains("Candidate: Sanket"));
            assertTrue(extracted.contains("Overall Score: 88 / 100"));
            assertTrue(extracted.contains("Two Sum Indices"));
            assertTrue(extracted.contains("Microtask queue starvation"));
        }
    }
}

@WebMvcTest(AnalyticsController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        RateLimitService.class,
        RateLimitInterceptor.class,
        WebMvcConfig.class
})
@TestPropertySource(properties = "app.rate-limit.requests-per-minute=100")
class AnalyticsControllerApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AnalyticsService analyticsService;

    @Test
    void analyticsEndpointRequiresJwtAndEnforcesPrincipalOwnership() throws Exception {
        mockMvc.perform(get("/api/analytics/me"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/analytics/Sanket"))
                .andExpect(status().isUnauthorized());

        when(analyticsService.getUserAnalytics("Sanket")).thenReturn(Map.of(
                "username", "Sanket",
                "summary", Map.of("totalSessions", 3, "averageScore", 81, "bestScore", 90, "latestDelta", 6),
                "score_trends", List.of(Map.of("session", "S1", "score", 75)),
                "skill_radar", List.of(Map.of("skill", "Communication", "score", 80, "fullMark", 100)),
                "weak_topics", List.of(Map.of("topic", "Caching", "count", 2)),
                "recommended_topics", List.of(Map.of("title", "Caching", "priority", "High", "suggestedTrack", "backend"))
        ));

        String sanketToken = jwtService.generateToken("u-1", "Sanket", "sanket@example.com");
        String attackerToken = jwtService.generateToken("u-2", "Attacker", "attacker@example.com");

        mockMvc.perform(get("/api/analytics/me")
                        .header("Authorization", "Bearer " + sanketToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalSessions").value(3))
                .andExpect(jsonPath("$.score_trends[0].score").value(75))
                .andExpect(jsonPath("$.weak_topics[0].topic").value("Caching"))
                .andExpect(jsonPath("$.recommended_topics[0].title").value("Caching"));

        mockMvc.perform(get("/api/analytics/Sanket")
                        .header("Authorization", "Bearer " + sanketToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.totalSessions").value(3));

        mockMvc.perform(get("/api/analytics/Sanket")
                        .header("Authorization", "Bearer " + attackerToken))
                .andExpect(status().isForbidden());
        verify(analyticsService, never()).getUserAnalytics("Attacker");
    }
}
