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
            String lastAnswer,
            String focusTrack,
            Map<String, Object> resumeContext
    ) {
        public GenerateQuestionRequest(
                String techStack,
                String section,
                String difficulty,
                List<String> history,
                String lastAnswer) {
            this(techStack, section, difficulty, history, lastAnswer, null, null);
        }
    }

    public record SubmitInterviewRequest(
            String username,
            String techStack,
            List<Map<String, Object>> qnaHistory,
            Integer overallScore,
            Map<String, Object> finalReport,
            Map<String, Object> codingSubmission
    ) {
        public SubmitInterviewRequest(
                String username,
                String techStack,
                List<Map<String, Object>> qnaHistory,
                Integer overallScore,
                Map<String, Object> finalReport) {
            this(username, techStack, qnaHistory, overallScore, finalReport, null);
        }
    }
}
