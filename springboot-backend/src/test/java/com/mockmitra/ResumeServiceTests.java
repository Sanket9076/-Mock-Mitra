package com.mockmitra;

import com.mockmitra.config.RateLimitInterceptor;
import com.mockmitra.config.SecurityConfig;
import com.mockmitra.config.WebMvcConfig;
import com.mockmitra.controller.ResumeController;
import com.mockmitra.security.JwtAuthenticationFilter;
import com.mockmitra.security.JwtService;
import com.mockmitra.service.AiService;
import com.mockmitra.service.RateLimitService;
import com.mockmitra.service.ResumeService;
import com.mockmitra.service.ResumeService.ResumeProfile;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PdfTestHelper {
    static byte[] createSampleResumePdf(String... lines) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 720);
                for (String line : lines) {
                    cs.showText(line);
                    cs.newLineAtOffset(0, -18);
                }
                cs.endText();
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}

class ResumeServiceTest {

    @Test
    void extractsPdfTextWithPdfBoxStoresProfileWithTtlAndAllowsDelete() throws Exception {
        AiService aiService = mock(AiService.class);
        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "skills", List.of("Java", "Spring Boot", "MongoDB"),
                "projects", List.of(Map.of(
                        "name", "Mock Mitra",
                        "summary", "AI mock interview platform using React and Spring Boot.",
                        "tech_stack", List.of("Java", "React", "MongoDB")
                )),
                "recommended_track", "java",
                "experience_summary", "Full stack engineer experienced in Java and React."
        ));

        AtomicLong nowMillis = new AtomicLong(1_700_000_000_000L);
        Clock mutableClock = new Clock() {
            @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return Instant.ofEpochMilli(nowMillis.get()); }
        };

        ResumeService service = new ResumeService(aiService, 5 * 1024 * 1024L, 30L, mutableClock);
        byte[] pdfBytes = PdfTestHelper.createSampleResumePdf(
                "Sanket - Software Engineer",
                "Skills: Java, Spring Boot, React, MongoDB",
                "Project: Mock Mitra AI technical interview platform"
        );
        MockMultipartFile file = new MockMultipartFile(
                "file", "sanket_resume.pdf", "application/pdf", pdfBytes
        );

        ResumeProfile profile = service.processUpload("sanket", file, "auto");
        assertEquals("sanket_resume.pdf", profile.fileName());
        assertEquals("java", profile.targetTrack());
        assertTrue(profile.skills().contains("Spring Boot"));
        assertEquals("Mock Mitra", profile.projects().get(0).name());
        assertFalse(profile.degraded());
        assertTrue(service.getProfile("sanket").isPresent());

        // Delete explicitly removes profile immediately
        assertTrue(service.deleteProfile("sanket"));
        assertTrue(service.getProfile("sanket").isEmpty());

        // Re-upload then verify TTL auto-expiration after 31 minutes
        service.processUpload("sanket", file, "java");
        assertTrue(service.getProfile("sanket").isPresent());
        nowMillis.addAndGet(31 * 60_000L);
        assertTrue(service.getProfile("sanket").isEmpty());
    }

    @Test
    void rejectsNonPdfSpoofedExtensionAndOversizedFiles() throws Exception {
        AiService aiService = mock(AiService.class);
        ResumeService service = new ResumeService(aiService, 2048L, 30L, Clock.systemUTC());

        MockMultipartFile textFile = new MockMultipartFile(
                "file", "notes.txt", "text/plain", "Just plain text".getBytes(StandardCharsets.UTF_8)
        );
        assertThrows(IllegalArgumentException.class, () -> service.processUpload("u", textFile, "node"));

        MockMultipartFile spoofedPdf = new MockMultipartFile(
                "file", "fake.pdf", "application/pdf", "Not actually a PDF header".getBytes(StandardCharsets.UTF_8)
        );
        assertThrows(IllegalArgumentException.class, () -> service.processUpload("u", spoofedPdf, "node"));

        byte[] oversized = new byte[4096];
        System.arraycopy("%PDF-1.4\n".getBytes(StandardCharsets.US_ASCII), 0, oversized, 0, 9);
        MockMultipartFile bigPdf = new MockMultipartFile(
                "file", "huge.pdf", "application/pdf", oversized
        );
        assertThrows(IllegalArgumentException.class, () -> service.processUpload("u", bigPdf, "node"));
    }
}

@WebMvcTest(ResumeController.class)
@Import({
        SecurityConfig.class,
        JwtService.class,
        JwtAuthenticationFilter.class,
        ResumeService.class,
        RateLimitService.class,
        RateLimitInterceptor.class,
        WebMvcConfig.class
})
@TestPropertySource(properties = "app.rate-limit.requests-per-minute=100")
class ResumeControllerApiTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AiService aiService;

    @Test
    void uploadStatusAndDeleteResumeFlowRequiresJwtAndClearsCleanly() throws Exception {
        byte[] pdfBytes = PdfTestHelper.createSampleResumePdf(
                "Alice Candidate - Backend Engineer",
                "Skills: Java, Spring Boot, Docker, PostgreSQL",
                "Project: Payment Gateway Engine handling high concurrency transactions"
        );
        MockMultipartFile pdf = new MockMultipartFile("file", "alice.pdf", "application/pdf", pdfBytes);

        // Unauthenticated upload rejected
        mockMvc.perform(multipart("/api/resume/upload").file(pdf))
                .andExpect(status().isUnauthorized());

        when(aiService.callJson(anyString(), any(), any())).thenReturn(Map.of(
                "skills", List.of("Java", "Spring Boot", "Docker"),
                "projects", List.of(Map.of(
                        "name", "Payment Gateway Engine",
                        "summary", "High-throughput payment service.",
                        "tech_stack", List.of("Java", "Spring Boot")
                )),
                "recommended_track", "java",
                "experience_summary", "Backend developer building resilient Java services."
        ));

        String token = jwtService.generateToken("u-alice", "Alice", "alice@example.com");

        mockMvc.perform(multipart("/api/resume/upload")
                        .file(pdf)
                        .param("targetTrack", "auto")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasResume").value(true))
                .andExpect(jsonPath("$.targetTrack").value("java"))
                .andExpect(jsonPath("$.skills[0]").value("Java"))
                .andExpect(jsonPath("$.projects[0].name").value("Payment Gateway Engine"));

        mockMvc.perform(get("/api/resume/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasResume").value(true));

        mockMvc.perform(delete("/api/resume")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true));

        mockMvc.perform(get("/api/resume/status")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasResume").value(false));
    }

    @Test
    void invalidNonPdfUploadReturns400JsonError() throws Exception {
        String token = jwtService.generateToken("u-alice", "Alice", "alice@example.com");
        MockMultipartFile badFile = new MockMultipartFile(
                "file", "bad.txt", "text/plain", "hello world".getBytes(StandardCharsets.UTF_8)
        );

        mockMvc.perform(multipart("/api/resume/upload")
                        .file(badFile)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
    }
}
