package com.mockmitra.controller;

import com.mockmitra.service.CodingProblemService;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.Judge0Service;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/coding")
public class CodingController {

    private final CodingProblemService codingProblemService;
    private final Judge0Service judge0Service;
    private final InterviewService interviewService;

    public CodingController(
            CodingProblemService codingProblemService,
            Judge0Service judge0Service,
            InterviewService interviewService) {
        this.codingProblemService = codingProblemService;
        this.judge0Service = judge0Service;
        this.interviewService = interviewService;
    }

    @GetMapping("/problems")
    public ResponseEntity<List<Map<String, Object>>> getProblems(
            @RequestParam(value = "track", required = false, defaultValue = "backend") String track) {
        return ResponseEntity.ok(codingProblemService.getProblemsForTrack(track));
    }

    @PostMapping("/run")
    public ResponseEntity<Map<String, Object>> runCode(@RequestBody Map<String, String> payload) {
        String problemId = payload.get("problemId");
        String language = payload.get("language");
        String sourceCode = payload.get("sourceCode");
        return ResponseEntity.ok(judge0Service.executeSubmission(problemId, language, sourceCode));
    }

    @PostMapping("/review")
    public ResponseEntity<Map<String, Object>> reviewCode(@RequestBody Map<String, Object> payload) {
        return ResponseEntity.ok(interviewService.evaluateCodingSubmission(payload));
    }
}
