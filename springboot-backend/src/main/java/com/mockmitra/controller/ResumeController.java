package com.mockmitra.controller;

import com.mockmitra.service.ResumeService;
import com.mockmitra.service.ResumeService.ResumeProfile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

@RestController
@RequestMapping("/api/resume")
public class ResumeController {

    private final ResumeService resumeService;

    public ResumeController(ResumeService resumeService) {
        this.resumeService = resumeService;
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> uploadResume(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "targetTrack", required = false) String targetTrack,
            Authentication authentication) {
        String username = resolveUsername(authentication);
        ResumeProfile profile = resumeService.processUpload(username, file, targetTrack);
        return ResponseEntity.ok(profile.toMap());
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getResumeStatus(Authentication authentication) {
        String username = resolveUsername(authentication);
        return ResponseEntity.ok(
                resumeService.getProfile(username)
                        .map(ResumeProfile::toMap)
                        .orElse(Map.of("hasResume", false))
        );
    }

    @DeleteMapping
    public ResponseEntity<Map<String, Object>> deleteResume(Authentication authentication) {
        String username = resolveUsername(authentication);
        boolean deleted = resumeService.deleteProfile(username);
        return ResponseEntity.ok(Map.of(
                "deleted", deleted,
                "message", deleted ? "Resume data deleted." : "No stored resume data found."
        ));
    }

    private String resolveUsername(Authentication authentication) {
        if (authentication != null && authentication.isAuthenticated() && authentication.getName() != null) {
            return authentication.getName();
        }
        return "Anonymous";
    }
}
