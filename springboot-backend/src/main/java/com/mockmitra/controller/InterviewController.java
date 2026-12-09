package com.mockmitra.controller;

import com.mockmitra.model.Interview;
import com.mockmitra.model.InterviewDtos.GenerateQuestionRequest;
import com.mockmitra.model.InterviewDtos.SubmitInterviewRequest;
import com.mockmitra.security.SecurityUtils;
import com.mockmitra.service.InterviewService;
import com.mockmitra.service.PdfReportService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/interview")
public class InterviewController {

    private final InterviewService interviewService;
    private final PdfReportService pdfReportService;

    public InterviewController(InterviewService interviewService, PdfReportService pdfReportService) {
        this.interviewService = interviewService;
        this.pdfReportService = pdfReportService;
    }

    @PostMapping("/generate-question")
    public ResponseEntity<Map<String, Object>> generateQuestion(@RequestBody GenerateQuestionRequest request) {
        return ResponseEntity.ok(interviewService.generateQuestion(request));
    }

    @PostMapping("/submit-and-analyze")
    public ResponseEntity<Map<String, Object>> submitAndAnalyze(
            @RequestBody SubmitInterviewRequest request,
            Authentication authentication) {
        String principal = resolveWritePrincipal(request, authentication);
        return ResponseEntity.ok(interviewService.submitAndAnalyze(principal, request));
    }

    @PostMapping("/evaluate-answer")
    public ResponseEntity<Map<String, Object>> evaluateAnswer(@RequestBody Map<String, String> payload) {
        return ResponseEntity.ok(interviewService.evaluateAnswer(payload.get("question"), payload.get("answer")));
    }

    @PostMapping("/save")
    public ResponseEntity<Map<String, String>> save(
            @RequestBody SubmitInterviewRequest request,
            Authentication authentication) {
        String principal = resolveWritePrincipal(request, authentication);
        interviewService.saveInterview(principal, request);
        return ResponseEntity.ok(Map.of("msg", "Interview history saved"));
    }

    @GetMapping("/history/me")
    public ResponseEntity<List<Interview>> getMyHistory(Authentication authentication) {
        String principal = SecurityUtils.requireAuthenticatedUsername(authentication);
        return ResponseEntity.ok(interviewService.getHistory(principal));
    }

    @GetMapping("/history/{username}")
    public ResponseEntity<List<Interview>> getHistory(
            @PathVariable String username,
            Authentication authentication) {
        String principal = SecurityUtils.requireMatchingUsername(authentication, username);
        return ResponseEntity.ok(interviewService.getHistory(principal));
    }

    @GetMapping(value = "/{id}/report.pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadReportPdf(@PathVariable String id, Authentication authentication) {
        String principal = SecurityUtils.requireAuthenticatedUsername(authentication);
        Interview interview = interviewService.getInterviewById(id).orElse(null);
        if (interview == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
        }
        String owner = interview.getUsername();
        if (owner == null
                || owner.isBlank()
                || "Anonymous".equalsIgnoreCase(owner.trim())
                || !principal.equals(owner.trim())) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        byte[] pdf = pdfReportService.generateInterviewReportPdf(interview);
        String safeId = id.replaceAll("[^a-zA-Z0-9_-]", "");
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mock-mitra-report-" + safeId + ".pdf\"")
                .body(pdf);
    }

    private String resolveWritePrincipal(SubmitInterviewRequest request, Authentication authentication) {
        String principal = SecurityUtils.requireAuthenticatedUsername(authentication);
        if (request != null
                && request.username() != null
                && !request.username().isBlank()
                && !principal.equals(request.username().trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Cannot submit or save interview for another user");
        }
        return principal;
    }
}
