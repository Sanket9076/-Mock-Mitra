package com.mockmitra.controller;

import com.mockmitra.model.Interview;
import com.mockmitra.model.InterviewDtos.GenerateQuestionRequest;
import com.mockmitra.model.InterviewDtos.SubmitInterviewRequest;
import com.mockmitra.service.InterviewService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/interview")
public class InterviewController {

    private final InterviewService interviewService;

    public InterviewController(InterviewService interviewService) {
        this.interviewService = interviewService;
    }

    @PostMapping("/generate-question")
    public ResponseEntity<Map<String, Object>> generateQuestion(@RequestBody GenerateQuestionRequest request) {
        return ResponseEntity.ok(interviewService.generateQuestion(request));
    }

    @PostMapping("/submit-and-analyze")
    public ResponseEntity<Map<String, Object>> submitAndAnalyze(@RequestBody SubmitInterviewRequest request) {
        return ResponseEntity.ok(interviewService.submitAndAnalyze(request));
    }

    @PostMapping("/evaluate-answer")
    public ResponseEntity<Map<String, Object>> evaluateAnswer(@RequestBody Map<String, String> payload) {
        return ResponseEntity.ok(interviewService.evaluateAnswer(payload.get("question"), payload.get("answer")));
    }

    @PostMapping("/save")
    public ResponseEntity<Map<String, String>> save(@RequestBody SubmitInterviewRequest request) {
        interviewService.saveInterview(request);
        return ResponseEntity.ok(Map.of("msg", "Interview history saved"));
    }

    @GetMapping("/history/{username}")
    public ResponseEntity<List<Interview>> getHistory(@PathVariable String username) {
        return ResponseEntity.ok(interviewService.getHistory(username));
    }
}
