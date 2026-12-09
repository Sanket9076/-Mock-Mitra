package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.config.RateLimitInterceptor;
import com.mockmitra.config.SecurityConfig;
import com.mockmitra.config.WebMvcConfig;
import com.mockmitra.controller.BotController;
import com.mockmitra.controller.InterviewController;
import com.mockmitra.repository.InterviewRepository;
import com.mockmitra.repository.UserRepository;
import com.mockmitra.security.JwtAuthenticationFilter;
import com.mockmitra.security.JwtService;
import com.mockmitra.service.AiService;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.PdfReportService;
import com.mockmitra.service.QuestionBankService;
import com.mockmitra.service.RateLimitService;
import com.mockmitra.service.RateLimitService.RateLimitDecision;
import com.mockmitra.service.ResumeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RateLimitServiceTest {

    private static Clock mutableClock(AtomicLong nowMillis) {
        return new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneId.of("UTC");
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return Instant.ofEpochMilli(nowMillis.get());
            }
        };
    }

    @Test
    void enforcesSlidingWindowPerKeyEvictsExpiredEntriesAndBoundsCacheSize() {
        AtomicLong nowMillis = new AtomicLong(1_700_000_000_000L);
        RateLimitService service = new RateLimitService(true, 2, mutableClock(nowMillis), 2L);

        RateLimitDecision d1 = service.checkAndConsume("user:alice");
        assertTrue(d1.allowed());
        assertEquals(1, d1.remaining());

        RateLimitDecision d2 = service.checkAndConsume("user:alice");
        assertTrue(d2.allowed());
        assertEquals(0, d2.remaining());

        RateLimitDecision d3 = service.checkAndConsume("user:alice");
        assertFalse(d3.allowed());
        assertTrue(d3.retryAfterSeconds() >= 1);

        // Separate user has an independent quota
        assertTrue(service.checkAndConsume("user:bob").allowed());
        // Cache size is bounded to maxBuckets = 2
        assertTrue(service.checkAndConsume("user:carol").allowed());
        assertTrue(service.estimatedBucketCount() <= 2);

        // Advance clock past 5-minute Caffeine idle TTL; stale entries evict cleanly
        nowMillis.addAndGet(305_000L);
        assertEquals(0L, service.estimatedBucketCount());
        assertTrue(service.checkAndConsume("user:alice").allowed());
    }

    @Test
    void trustedProxyResolverIgnoresSpoofedHeadersUnlessConfigured() {
        RateLimitService service = new RateLimitService(true, 10, Clock.systemUTC());
        ObjectMapper mapper = new ObjectMapper();

        RateLimitInterceptor zeroProxy = new RateLimitInterceptor(service, mapper, 0, 5, 30);
        MockHttpServletRequest spoofedDirect = new MockHttpServletRequest();
        spoofedDirect.setRemoteAddr("10.0.0.5");
        spoofedDirect.addHeader("X-Forwarded-For", "198.51.100.77");
        // Trusted proxy count = 0 must ignore X-Forwarded-For completely
        assertTrue(zeroProxy.resolveClientIp(spoofedDirect).equals("10.0.0.5"));

        RateLimitInterceptor singleProxy = new RateLimitInterceptor(service, mapper, 1, 5, 30);
        MockHttpServletRequest viaOneProxy = new MockHttpServletRequest();
        viaOneProxy.setRemoteAddr("172.16.0.1");
        viaOneProxy.addHeader("X-Forwarded-For", "9.9.9.9, 198.51.100.10");
        // Rightmost trusted hop (length - 1) picks real client IP, ignoring spoofed prefix 9.9.9.9
        assertEquals("198.51.100.10", singleProxy.resolveClientIp(viaOneProxy));

        RateLimitInterceptor twoProxies = new RateLimitInterceptor(service, mapper, 2, 5, 30);
        MockHttpServletRequest viaTwoProxies = new MockHttpServletRequest();
        viaTwoProxies.setRemoteAddr("127.0.0.1");
        viaTwoProxies.addHeader("X-Forwarded-For", "9.9.9.9, 198.51.100.10, 172.68.1.2");
        assertEquals("198.51.100.10", twoProxies.resolveClientIp(viaTwoProxies));
    }
}

@WebMvcTest({InterviewController.class, BotController.class})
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
@TestPropertySource(properties = {
        "app.rate-limit.enabled=true",
        "app.rate-limit.requests-per-minute=2",
        "app.rate-limit.bot-ip-requests-per-minute=2",
        "app.rate-limit.bot-global-requests-per-minute=3",
        "app.rate-limit.trusted-proxy-count=0"
})
class RateLimitApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AiService aiService;

    @MockitoBean
    private InterviewRepository interviewRepository;

    @MockitoBean
    private UserRepository userRepository;

    @Test
    void returns429WithRetryAfterForAuthenticatedUsersAndStrictBotIpPlusGlobalBudgets() throws Exception {
        String aliceToken = jwtService.generateToken("u-1", "Alice", "alice@example.com");
        String bobToken = jwtService.generateToken("u-2", "Bob", "bob@example.com");

        String body = objectMapper.writeValueAsString(Map.of(
                "techStack", "java",
                "section", "Technical",
                "difficulty", "Easy",
                "history", List.of()
        ));

        mockMvc.perform(post("/api/interview/generate-question")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", "1"));

        mockMvc.perform(post("/api/interview/generate-question")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(header().string("X-RateLimit-Remaining", "0"));

        mockMvc.perform(post("/api/interview/generate-question")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.error").exists())
                .andExpect(jsonPath("$.retryAfterSeconds").isNumber());

        // Bob has his own independent user limit
        mockMvc.perform(post("/api/interview/generate-question")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());

        // Public chatbot ignores X-Forwarded-For when trusted-proxy-count=0, enforces per-IP (2) and global (3)
        when(aiService.callText(anyString())).thenReturn("Hi");
        mockMvc.perform(post("/bot/chat")
                        .with(req -> { req.setRemoteAddr("198.51.100.10"); return req; })
                        .header("X-Forwarded-For", "1.1.1.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "hi"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/bot/chat")
                        .with(req -> { req.setRemoteAddr("198.51.100.10"); return req; })
                        .header("X-Forwarded-For", "2.2.2.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "hi again"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/bot/chat")
                        .with(req -> { req.setRemoteAddr("198.51.100.10"); return req; })
                        .header("X-Forwarded-For", "3.3.3.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "third same remoteAddr"))))
                .andExpect(status().isTooManyRequests());

        // Different IP gets 1 request (3rd global), then hits global budget (3)
        mockMvc.perform(post("/bot/chat")
                        .with(req -> { req.setRemoteAddr("203.0.113.55"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "other user"))))
                .andExpect(status().isOk());
        mockMvc.perform(post("/bot/chat")
                        .with(req -> { req.setRemoteAddr("203.0.113.56"); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("prompt", "global cap"))))
                .andExpect(status().isTooManyRequests());
    }
}
