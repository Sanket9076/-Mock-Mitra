package com.mockmitra.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    public AiService(
            ObjectMapper objectMapper,
            @Value("${app.ai.base-url:https://integrate.api.nvidia.com/v1}") String baseUrl,
            @Value("${app.ai.api-key:}") String apiKey,
            @Value("${app.ai.model:meta/llama-3.3-70b-instruct}") String model) {
        this.objectMapper = objectMapper;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = model;

        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout((int) Duration.ofSeconds(15).toMillis());
        requestFactory.setReadTimeout((int) Duration.ofSeconds(60).toMillis());

        this.restClient = RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public String callText(String prompt) {
        return invokeChatCompletions(prompt, false);
    }

    public Map<String, Object> callJson(String prompt) {
        String raw = invokeChatCompletions(prompt, true);
        Map<String, Object> parsed = extractJson(raw);
        if (parsed == null) {
            throw new IllegalStateException("AI response did not contain valid JSON");
        }
        return parsed;
    }

    @SuppressWarnings("unchecked")
    private String invokeChatCompletions(String prompt, boolean jsonMode) {
        if (apiKey.isEmpty()) {
            throw new IllegalStateException("NVIDIA_API_KEY is not configured");
        }

        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", List.of(Map.of("role", "user", "content", prompt)));
        if (jsonMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }

        Map<String, Object> response = restClient.post()
                .uri("/chat/completions")
                .header("Authorization", "Bearer " + apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(Map.class);

        if (response == null || !(response.get("choices") instanceof List<?> choices) || choices.isEmpty()) {
            throw new IllegalStateException("Empty response from AI provider");
        }

        Object firstChoice = choices.get(0);
        if (!(firstChoice instanceof Map<?, ?> choiceMap)
                || !(choiceMap.get("message") instanceof Map<?, ?> messageMap)
                || !(messageMap.get("content") instanceof String content)) {
            throw new IllegalStateException("Unexpected AI response structure");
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
