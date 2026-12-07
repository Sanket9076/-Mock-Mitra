package com.mockmitra.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    private final ObjectMapper objectMapper;
    private final RestClient geminiClient;
    private final RestClient nvidiaClient;
    private final String provider;
    private final String geminiApiKey;
    private final String geminiModel;
    private final String nvidiaApiKey;
    private final String nvidiaModel;

    @Autowired
    public AiService(
            ObjectMapper objectMapper,
            @Value("${app.ai.provider:auto}") String provider,
            @Value("${app.ai.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}") String geminiBaseUrl,
            @Value("${app.ai.gemini.api-key:}") String geminiApiKey,
            @Value("${app.ai.gemini.model:gemini-2.5-flash}") String geminiModel,
            @Value("${app.ai.nvidia.base-url:https://integrate.api.nvidia.com/v1}") String nvidiaBaseUrl,
            @Value("${app.ai.nvidia.api-key:}") String nvidiaApiKey,
            @Value("${app.ai.nvidia.model:nvidia/nemotron-3.5-lightning-30b-a3b}") String nvidiaModel) {
        this(
                objectMapper,
                defaultBuilder(geminiBaseUrl).build(),
                defaultBuilder(nvidiaBaseUrl).build(),
                provider,
                geminiApiKey,
                geminiModel,
                nvidiaApiKey,
                nvidiaModel
        );
    }

    public AiService(
            ObjectMapper objectMapper,
            RestClient geminiClient,
            RestClient nvidiaClient,
            String provider,
            String geminiApiKey,
            String geminiModel,
            String nvidiaApiKey,
            String nvidiaModel) {
        this.objectMapper = objectMapper;
        this.geminiClient = geminiClient;
        this.nvidiaClient = nvidiaClient;
        this.provider = provider != null ? provider.trim().toLowerCase(Locale.ROOT) : "auto";
        this.geminiApiKey = geminiApiKey != null ? geminiApiKey.trim() : "";
        this.geminiModel = geminiModel;
        this.nvidiaApiKey = nvidiaApiKey != null ? nvidiaApiKey.trim() : "";
        this.nvidiaModel = nvidiaModel;
    }

    private static RestClient.Builder defaultBuilder(String baseUrl) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) Duration.ofSeconds(15).toMillis());
        requestFactory.setReadTimeout((int) Duration.ofSeconds(60).toMillis());
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory);
    }

    public String callText(String prompt) {
        return dispatch(prompt, false, null);
    }

    public Map<String, Object> callJson(String prompt) {
        return callJson(prompt, null, data -> data != null && !data.isEmpty());
    }

    public Map<String, Object> callJson(
            String prompt,
            Map<String, Object> responseSchema,
            Predicate<Map<String, Object>> validator) {
        String currentPrompt = prompt;
        for (int attempt = 0; attempt < 2; attempt++) {
            String raw = dispatch(currentPrompt, true, responseSchema);
            Map<String, Object> parsed = extractJson(raw);
            if (parsed != null && (validator == null || validator.test(parsed))) {
                return parsed;
            }
            if (attempt == 0) {
                log.warn("Malformed or schema-invalid JSON from AI on attempt 1; retrying once.");
                currentPrompt = prompt + "\n\nCRITICAL: Your previous output was malformed or missing required fields. "
                        + "Return ONLY a single valid JSON object matching the exact schema with all required fields.";
            }
        }
        throw new IllegalStateException("AI response failed JSON schema validation after retry");
    }

    public String resolveActiveProvider() {
        if ("gemini".equals(provider)) {
            return "gemini";
        }
        if ("nvidia".equals(provider)) {
            return "nvidia";
        }
        if (!geminiApiKey.isEmpty()) {
            return "gemini";
        }
        if (!nvidiaApiKey.isEmpty()) {
            return "nvidia";
        }
        return "none";
    }

    private String dispatch(String prompt, boolean jsonMode, Map<String, Object> responseSchema) {
        String active = resolveActiveProvider();
        return switch (active) {
            case "gemini" -> invokeGemini(prompt, jsonMode, responseSchema);
            case "nvidia" -> invokeNvidia(prompt, jsonMode);
            default -> throw new IllegalStateException("No AI API key configured (set GEMINI_API_KEY or NVIDIA_API_KEY)");
        };
    }

    @SuppressWarnings("unchecked")
    private String invokeGemini(String prompt, boolean jsonMode, Map<String, Object> responseSchema) {
        if (geminiApiKey.isEmpty()) {
            throw new IllegalStateException("GEMINI_API_KEY is not configured");
        }

        Map<String, Object> genConfig = new HashMap<>();
        genConfig.put("temperature", jsonMode ? 0.2 : 0.7);
        if (jsonMode) {
            genConfig.put("responseMimeType", "application/json");
            if (responseSchema != null && !responseSchema.isEmpty()) {
                genConfig.put("responseSchema", responseSchema);
            }
        }

        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of(
                        "role", "user",
                        "parts", List.of(Map.of("text", prompt))
                )),
                "generationConfig", genConfig
        );

        Map<String, Object> response = geminiClient.post()
                .uri("/models/{model}:generateContent?key={key}", geminiModel, geminiApiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null || !(response.get("candidates") instanceof List<?> candidates) || candidates.isEmpty()) {
            throw new IllegalStateException("Empty response from Gemini API");
        }

        Object first = candidates.get(0);
        if (!(first instanceof Map<?, ?> candidateMap)
                || !(candidateMap.get("content") instanceof Map<?, ?> contentMap)
                || !(contentMap.get("parts") instanceof List<?> parts)
                || parts.isEmpty()
                || !(parts.get(0) instanceof Map<?, ?> partMap)
                || !(partMap.get("text") instanceof String text)) {
            throw new IllegalStateException("Unexpected Gemini response structure");
        }

        return text;
    }

    @SuppressWarnings("unchecked")
    private String invokeNvidia(String prompt, boolean jsonMode) {
        if (nvidiaApiKey.isEmpty()) {
            throw new IllegalStateException("NVIDIA_API_KEY is not configured");
        }

        Map<String, Object> body = new HashMap<>();
        body.put("model", nvidiaModel);
        body.put("temperature", jsonMode ? 0.2 : 0.7);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        if (jsonMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }

        Map<String, Object> response = nvidiaClient.post()
                .uri("/chat/completions")
                .header("Authorization", "Bearer " + nvidiaApiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null || !(response.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
            throw new IllegalStateException("Empty response from NVIDIA NIM");
        }

        Object firstChoice = choices.get(0);
        if (!(firstChoice instanceof Map<?, ?> choiceMap)
                || !(choiceMap.get("message") instanceof Map<?, ?> messageMap)
                || !(messageMap.get("content") instanceof String content)) {
            throw new IllegalStateException("Unexpected NVIDIA NIM response structure");
        }

        return content;
    }

    public Map<String, Object> extractJson(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        int firstBrace = text.indexOf('{');
        int lastBrace = text.lastIndexOf('}');
        if (firstBrace == -1 || lastBrace <= firstBrace) {
            return null;
        }
        try {
            return objectMapper.readValue(text.substring(firstBrace, lastBrace + 1), new TypeReference<>() {});
        } catch (Exception e) {
            log.warn("Failed to parse JSON from AI response: {}", e.getMessage());
            return null;
        }
    }
}
