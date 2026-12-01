package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.service.AiService;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AiServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void autoProviderPrefersGeminiWhenGeminiKeyIsPresent() {
        AiService service = new AiService(
                objectMapper,
                "auto",
                "https://generativelanguage.googleapis.com/v1beta",
                "gemini-test-key",
                "gemini-2.5-flash",
                "https://integrate.api.nvidia.com/v1",
                "nvidia-test-key",
                "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        assertEquals("gemini", service.resolveActiveProvider());
    }

    @Test
    void autoProviderFallsBackToNvidiaWhenOnlyNvidiaKeyIsPresent() {
        AiService service = new AiService(
                objectMapper,
                "auto",
                "https://generativelanguage.googleapis.com/v1beta",
                "",
                "gemini-2.5-flash",
                "https://integrate.api.nvidia.com/v1",
                "nvidia-test-key",
                "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        assertEquals("nvidia", service.resolveActiveProvider());
    }

    @Test
    void extractsJsonWrappedInMarkdownCodeFence() {
        AiService service = new AiService(
                objectMapper,
                "auto",
                "https://generativelanguage.googleapis.com/v1beta",
                "",
                "gemini-2.5-flash",
                "https://integrate.api.nvidia.com/v1",
                "",
                "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        Map<String, Object> parsed = service.extractJson("```json\n{\"overall_score\": 92}\n```");
        assertNotNull(parsed);
        assertEquals(92, parsed.get("overall_score"));
    }
}
