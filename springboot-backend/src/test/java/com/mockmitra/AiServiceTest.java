package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.service.AiService;
import com.mockmitra.service.AiUnavailableException;
import com.mockmitra.service.EvaluationRubric;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.RetryConfig;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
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

        assertThrows(AiUnavailableException.class, () -> service.callJson(
                "Generate one question",
                EvaluationRubric.questionSchema(),
                EvaluationRubric::isValidQuestion
        ));
        server.verify();
    }

    @Test
    void retriesTransient503AndSucceeds() {
        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();

        RetryRegistry retryRegistry = fastRetryRegistry(3);
        AiService service = new AiService(
                objectMapper,
                geminiBuilder.build(),
                RestClient.builder().baseUrl("http://localhost").build(),
                CircuitBreakerRegistry.ofDefaults(),
                retryRegistry,
                "gemini", "test-key", "gemini-2.5-flash", "", ""
        );

        String okEnvelope = """
                {"candidates":[{"content":{"parts":[{"text":"Healthy response after retry"}]}}]}""";

        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=test-key"))
                .andRespond(withSuccess(okEnvelope, MediaType.APPLICATION_JSON));

        String response = service.callText("ping");
        assertEquals("Healthy response after retry", response);
        geminiServer.verify();
    }

    @Test
    void fallsBackFromGeminiToNvidiaWhenGeminiFails() {
        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();

        RestClient.Builder nvidiaBuilder = RestClient.builder().baseUrl("https://integrate.api.nvidia.com/v1");
        MockRestServiceServer nvidiaServer = MockRestServiceServer.bindTo(nvidiaBuilder).build();

        AiService service = new AiService(
                objectMapper,
                geminiBuilder.build(),
                nvidiaBuilder.build(),
                CircuitBreakerRegistry.ofDefaults(),
                fastRetryRegistry(1),
                "auto", "gemini-key", "gemini-2.5-flash", "nvidia-key", "nvidia-model"
        );

        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=gemini-key"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

        String nvidiaResponse = """
                {"choices":[{"message":{"content":"Answer from NVIDIA NIM fallback"}}]}""";
        nvidiaServer.expect(requestTo("https://integrate.api.nvidia.com/v1/chat/completions"))
                .andExpect(header("Authorization", "Bearer nvidia-key"))
                .andRespond(withSuccess(nvidiaResponse, MediaType.APPLICATION_JSON));

        String result = service.callText("Explain Kafka");
        assertEquals("Answer from NVIDIA NIM fallback", result);
        geminiServer.verify();
        nvidiaServer.verify();
    }

    @Test
    void circuitBreakerOpensAfterFailuresAndSkipsGeminiOnSubsequentCall() {
        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();

        RestClient.Builder nvidiaBuilder = RestClient.builder().baseUrl("https://integrate.api.nvidia.com/v1");
        MockRestServiceServer nvidiaServer = MockRestServiceServer.bindTo(nvidiaBuilder).build();

        CircuitBreakerRegistry cbRegistry = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom()
                .slidingWindowSize(4)
                .minimumNumberOfCalls(2)
                .failureRateThreshold(50f)
                .waitDurationInOpenState(Duration.ofSeconds(30))
                .build());

        AiService service = new AiService(
                objectMapper,
                geminiBuilder.build(),
                nvidiaBuilder.build(),
                cbRegistry,
                fastRetryRegistry(1),
                "auto", "gemini-key", "gemini-2.5-flash", "nvidia-key", "nvidia-model"
        );

        geminiServer.expect(times(2), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=gemini-key"))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        String nvidiaResponse = """
                {"choices":[{"message":{"content":"Handled by NVIDIA"}}]}""";
        nvidiaServer.expect(times(3), requestTo("https://integrate.api.nvidia.com/v1/chat/completions"))
                .andRespond(withSuccess(nvidiaResponse, MediaType.APPLICATION_JSON));

        // First two calls fail on Gemini and trip the circuit breaker (falling back to NVIDIA)
        assertEquals("Handled by NVIDIA", service.callText("q1"));
        assertEquals("Handled by NVIDIA", service.callText("q2"));
        assertEquals(CircuitBreaker.State.OPEN, cbRegistry.circuitBreaker("geminiAi").getState());

        // Third call skips Gemini completely (only 2 expectations on geminiServer) and goes straight to NVIDIA
        assertEquals("Handled by NVIDIA", service.callText("q3"));

        geminiServer.verify();
        nvidiaServer.verify();
    }

    @Test
    void throwsAiUnavailableExceptionWhenAllProvidersFail() {
        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();

        RestClient.Builder nvidiaBuilder = RestClient.builder().baseUrl("https://integrate.api.nvidia.com/v1");
        MockRestServiceServer nvidiaServer = MockRestServiceServer.bindTo(nvidiaBuilder).build();

        AiService service = new AiService(
                objectMapper,
                geminiBuilder.build(),
                nvidiaBuilder.build(),
                CircuitBreakerRegistry.ofDefaults(),
                fastRetryRegistry(1),
                "auto", "gemini-key", "gemini-2.5-flash", "nvidia-key", "nvidia-model"
        );

        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=gemini-key"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        nvidiaServer.expect(requestTo("https://integrate.api.nvidia.com/v1/chat/completions"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThrows(AiUnavailableException.class, () -> service.callText("test"));
        geminiServer.verify();
        nvidiaServer.verify();
    }

    @Test
    void fallsBackToSecondaryGeminiModelWhenPrimaryReturns503AndNoNvidiaKeyConfigured() {
        RestClient.Builder geminiBuilder = RestClient.builder().baseUrl("https://generativelanguage.googleapis.com/v1beta");
        MockRestServiceServer geminiServer = MockRestServiceServer.bindTo(geminiBuilder).build();

        AiService service = new AiService(
                objectMapper,
                geminiBuilder.build(),
                RestClient.builder().baseUrl("http://localhost").build(),
                CircuitBreakerRegistry.ofDefaults(),
                fastRetryRegistry(1),
                "auto", "gemini-key", "gemini-2.5-flash", "gemini-2.5-flash-lite", "", ""
        );

        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=gemini-key"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        String liteOk = """
                {"candidates":[{"content":{"parts":[{"text":"Handled by gemini-2.5-flash-lite"}]}}]}""";
        geminiServer.expect(requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash-lite:generateContent?key=gemini-key"))
                .andRespond(withSuccess(liteOk, MediaType.APPLICATION_JSON));

        String result = service.callText("ping");
        assertEquals("Handled by gemini-2.5-flash-lite", result);
        geminiServer.verify();
    }

    private RetryRegistry fastRetryRegistry(int maxAttempts) {
        return RetryRegistry.of(RetryConfig.custom()
                .maxAttempts(maxAttempts)
                .intervalFunction(IntervalFunction.of(Duration.ofMillis(5)))
                .retryOnException(ex -> ex instanceof HttpServerErrorException || ex instanceof ResourceAccessException)
                .build());
    }
}
