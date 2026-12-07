package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.service.AiService;
import com.mockmitra.service.EvaluationRubric;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class AiServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void autoProviderPrefersGeminiWhenGeminiKeyIsPresent() {
        RestClient unused = RestClient.builder().baseUrl("http://localhost").build();
        AiService service = new AiService(
                objectMapper, unused, unused,
                "auto", "gemini-test-key", "gemini-2.5-flash",
                "nvidia-test-key", "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        assertEquals("gemini", service.resolveActiveProvider());
    }

    @Test
    void autoProviderFallsBackToNvidiaWhenOnlyNvidiaKeyIsPresent() {
        RestClient unused = RestClient.builder().baseUrl("http://localhost").build();
        AiService service = new AiService(
                objectMapper, unused, unused,
                "auto", "", "gemini-2.5-flash",
                "nvidia-test-key", "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        assertEquals("nvidia", service.resolveActiveProvider());
    }

    @Test
    void extractsJsonWrappedInMarkdownCodeFence() {
        RestClient unused = RestClient.builder().baseUrl("http://localhost").build();
        AiService service = new AiService(
                objectMapper, unused, unused,
                "auto", "", "gemini-2.5-flash",
                "", "nvidia/nemotron-3.5-lightning-30b-a3b"
        );
        Map<String, Object> parsed = service.extractJson("```json\n{\"overall_score\": 92}\n```");
        assertNotNull(parsed);
        assertEquals(92, parsed.get("overall_score"));
    }

    @Test
    void geminiJsonCallSendsResponseSchemaAndParsesStructuredOutput() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiService service = new AiService(
                objectMapper, builder.build(), RestClient.builder().baseUrl("http://localhost").build(),
                "gemini", "test-key", "gemini-2.5-flash", "", ""
        );

        String geminiEnvelope = """
                {
                  "candidates": [{
                    "content": {
                      "parts": [{
                        "text": "{\\"section\\":\\"Technical\\",\\"difficulty\\":\\"Easy\\",\\"question\\":\\"What is JVM?\\"}"
                      }]
                    }
                  }]
                }""";

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(containsString("\"responseMimeType\":\"application/json\"")))
                .andExpect(content().string(containsString("\"responseSchema\"")))
                .andRespond(withSuccess(geminiEnvelope, MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.callJson(
                "Generate one question",
                EvaluationRubric.questionSchema(),
                EvaluationRubric::isValidQuestion
        );

        assertEquals("What is JVM?", result.get("question"));
        server.verify();
    }

    @Test
    void retriesOnceOnMalformedJsonAndSucceedsOnSecondAttempt() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiService service = new AiService(
                objectMapper, builder.build(), RestClient.builder().baseUrl("http://localhost").build(),
                "gemini", "test-key", "gemini-2.5-flash", "", ""
        );

        String malformedEnvelope = """
                {"candidates":[{"content":{"parts":[{"text":"{not valid json"}]}}]}""";
        String validEnvelope = """
                {"candidates":[{"content":{"parts":[{"text":"{\\"section\\":\\"Technical\\",\\"difficulty\\":\\"Medium\\",\\"question\\":\\"Explain Spring IoC.\\"}"}]}}]}""";

        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andRespond(withSuccess(malformedEnvelope, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andExpect(content().string(containsString("CRITICAL: Your previous output was malformed")))
                .andRespond(withSuccess(validEnvelope, MediaType.APPLICATION_JSON));

        Map<String, Object> result = service.callJson(
                "Generate one question",
                EvaluationRubric.questionSchema(),
                EvaluationRubric::isValidQuestion
        );

        assertEquals("Explain Spring IoC.", result.get("question"));
        server.verify();
    }

    @Test
    void throwsAfterSingleRetryWhenSchemaRemainsInvalid() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        AiService service = new AiService(
                objectMapper, builder.build(), RestClient.builder().baseUrl("http://localhost").build(),
                "gemini", "test-key", "gemini-2.5-flash", "", ""
        );

        String invalidSchemaEnvelope = """
                {"candidates":[{"content":{"parts":[{"text":"{\\"section\\":\\"Technical\\"}"}]}}]}""";

        server.expect(times(2), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andRespond(withSuccess(invalidSchemaEnvelope, MediaType.APPLICATION_JSON));

        assertThrows(IllegalStateException.class, () -> service.callJson(
                "Generate one question",
                EvaluationRubric.questionSchema(),
                EvaluationRubric::isValidQuestion
        ));
        server.verify();
    }
}
