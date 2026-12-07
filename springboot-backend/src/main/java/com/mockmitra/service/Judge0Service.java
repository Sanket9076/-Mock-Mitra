package com.mockmitra.service;

import com.mockmitra.service.CodingProblemService.CodingProblem;
import com.mockmitra.service.CodingProblemService.TestCase;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class Judge0Service {

    private static final Logger log = LoggerFactory.getLogger(Judge0Service.class);
    private static final int MAX_SOURCE_CHARS = 65_536;
    private static final Map<String, Integer> LANGUAGE_IDS = Map.of(
            "javascript", 63,
            "python", 71,
            "java", 62
    );

    private final RestClient judge0Client;
    private final CodingProblemService codingProblemService;
    private final String apiKey;
    private final String apiHost;

    @Autowired
    public Judge0Service(
            CodingProblemService codingProblemService,
            @Value("${app.judge0.base-url:https://ce.judge0.com}") String baseUrl,
            @Value("${app.judge0.api-key:}") String apiKey,
            @Value("${app.judge0.api-host:}") String apiHost,
            @Value("${app.judge0.timeout-ms:15000}") int timeoutMs) {
        this(
                defaultBuilder(baseUrl, timeoutMs).build(),
                codingProblemService,
                apiKey,
                apiHost
        );
    }

    public Judge0Service(
            RestClient judge0Client,
            CodingProblemService codingProblemService,
            String apiKey,
            String apiHost) {
        this.judge0Client = judge0Client;
        this.codingProblemService = codingProblemService;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.apiHost = apiHost != null ? apiHost.trim() : "";
    }

    public Map<String, Object> executeSubmission(String problemId, String language, String sourceCode) {
        CodingProblem problem = codingProblemService.findById(problemId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown coding problem: " + problemId));

        if (sourceCode == null || sourceCode.isBlank()) {
            throw new IllegalArgumentException("Source code cannot be empty.");
        }
        if (sourceCode.length() > MAX_SOURCE_CHARS) {
            throw new IllegalArgumentException("Source code exceeds maximum length.");
        }

        String normalizedLang = language != null ? language.trim().toLowerCase(Locale.ROOT) : "";
        Integer languageId = LANGUAGE_IDS.get(normalizedLang);
        if (languageId == null) {
            throw new IllegalArgumentException("Unsupported language: " + language + ". Supported: javascript, python, java.");
        }

        List<Map<String, Object>> testResults = new ArrayList<>();
        int passedCount = 0;
        long totalRuntimeMs = 0L;
        int measuredRuns = 0;

        for (TestCase tc : problem.testCases()) {
            Map<String, Object> judgeResp = submitSingleCase(languageId, sourceCode, tc.stdin(), tc.expectedOutput());
            Map<String, Object> parsed = evaluateSingleResponse(tc, judgeResp);
            if (Boolean.TRUE.equals(parsed.get("passed"))) {
                passedCount++;
            }
            if (parsed.get("runtimeMs") instanceof Number rt && rt.longValue() >= 0) {
                totalRuntimeMs += rt.longValue();
                measuredRuns++;
            }
            testResults.add(parsed);
        }

        int totalCount = testResults.size();
        long avgRuntimeMs = measuredRuns > 0 ? Math.round((double) totalRuntimeMs / measuredRuns) : 0L;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("problemId", problem.id());
        summary.put("problemTitle", problem.title());
        summary.put("language", normalizedLang);
        summary.put("passedCount", passedCount);
        summary.put("totalCount", totalCount);
        summary.put("allPassed", totalCount > 0 && passedCount == totalCount);
        summary.put("avgRuntimeMs", avgRuntimeMs);
        summary.put("testResults", testResults);
        return summary;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> submitSingleCase(int languageId, String sourceCode, String stdin, String expectedOutput) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("language_id", languageId);
        payload.put("source_code", sourceCode);
        payload.put("stdin", stdin != null ? stdin : "");
        payload.put("expected_output", expectedOutput != null ? expectedOutput : "");
        payload.put("cpu_time_limit", 3);

        try {
            RestClient.RequestBodySpec reqSpec = judge0Client.post()
                    .uri("/submissions?base64_encoded=false&wait=true")
                    .contentType(MediaType.APPLICATION_JSON);

            if (!apiKey.isEmpty()) {
                reqSpec = reqSpec.header("X-RapidAPI-Key", apiKey);
                if (!apiHost.isEmpty()) {
                    reqSpec = reqSpec.header("X-RapidAPI-Host", apiHost);
                }
            }

            Map<String, Object> response = reqSpec.body(payload).retrieve().body(Map.class);
            if (response == null) {
                throw new Judge0UnavailableException("Empty response received from Judge0 sandbox.");
            }
            return response;
        } catch (RestClientResponseException ex) {
            log.warn("Judge0 HTTP error {}: {}", ex.getStatusCode(), ex.getMessage());
            throw new Judge0UnavailableException(
                    "Code execution sandbox returned HTTP " + ex.getStatusCode().value()
                            + ". Check JUDGE0_BASE_URL / JUDGE0_API_KEY configuration.",
                    ex
            );
        } catch (RestClientException ex) {
            log.warn("Judge0 connectivity error: {}", ex.getMessage());
            throw new Judge0UnavailableException(
                    "Code execution sandbox (Judge0) is currently unreachable. Please verify Judge0 configuration or try again shortly.",
                    ex
            );
        }
    }

    private Map<String, Object> evaluateSingleResponse(TestCase tc, Map<String, Object> judgeResp) {
        int statusId = 0;
        String statusDescription = "Unknown";
        if (judgeResp.get("status") instanceof Map<?, ?> statusMap) {
            if (statusMap.get("id") instanceof Number n) {
                statusId = n.intValue();
            }
            if (statusMap.get("description") instanceof String d) {
                statusDescription = d;
            }
        }

        String actualOutput = normalizeOutput(judgeResp.get("stdout") instanceof String s ? s : "");
        String expected = normalizeOutput(tc.expectedOutput());
        String stderr = judgeResp.get("stderr") instanceof String s ? s.trim() : "";
        String compileOutput = judgeResp.get("compile_output") instanceof String s ? s.trim() : "";

        boolean passed = (statusId == 3) && expected.equals(actualOutput);
        long runtimeMs = parseRuntimeMs(judgeResp.get("time"));
        Integer memoryKb = judgeResp.get("memory") instanceof Number m ? m.intValue() : null;

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("testCaseId", tc.id());
        row.put("hidden", tc.hidden());
        row.put("passed", passed);
        row.put("statusId", statusId);
        row.put("statusDescription", statusDescription);
        row.put("stdin", tc.hidden() ? "[Hidden test case]" : tc.stdin());
        row.put("expectedOutput", tc.hidden() ? "[Hidden]" : expected);
        row.put("actualOutput", tc.hidden() && !passed ? "[Hidden]" : actualOutput);
        row.put("stderr", stderr);
        row.put("compileOutput", compileOutput);
        row.put("runtimeMs", runtimeMs);
        row.put("memoryKb", memoryKb);
        return row;
    }

    private long parseRuntimeMs(Object rawTime) {
        if (rawTime instanceof Number n) {
            return Math.round(n.doubleValue() * 1000.0);
        }
        if (rawTime instanceof String s && !s.isBlank()) {
            try {
                return Math.round(Double.parseDouble(s.trim()) * 1000.0);
            } catch (NumberFormatException ignored) {
                return -1L;
            }
        }
        return -1L;
    }

    private String normalizeOutput(String raw) {
        return raw == null ? "" : raw.replace("\r\n", "\n").trim();
    }

    private static RestClient.Builder defaultBuilder(String baseUrl, int timeoutMs) {
        SimpleClientHttpRequestFactory rf = new SimpleClientHttpRequestFactory();
        rf.setConnectTimeout(Duration.ofMillis(Math.max(1000, timeoutMs)));
        rf.setReadTimeout(Duration.ofMillis(Math.max(1000, timeoutMs)));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(rf);
    }
}
