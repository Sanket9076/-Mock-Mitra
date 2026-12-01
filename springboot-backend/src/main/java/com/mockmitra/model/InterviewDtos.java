package com.mockmitra.model;

import java.util.List;
import java.util.Map;

public class InterviewDtos {

    public record ChatRequest(
            String prompt,
            String history
    ) {}

    public record GenerateQuestionRequest(
            String techStack,
            String section,
            String difficulty,
            List<String> history,
            String lastAnswer
    ) {}

    public record SubmitInterviewRequest(
            String username,
            String techStack,
            List<Map<String, Object>> qnaHistory,
            Integer overallScore,
            Map<String, Object> finalReport
    ) {}
}
