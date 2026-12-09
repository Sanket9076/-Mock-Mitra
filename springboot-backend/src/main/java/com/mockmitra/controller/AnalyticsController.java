package com.mockmitra.controller;

import com.mockmitra.security.SecurityUtils;
import com.mockmitra.service.AnalyticsService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> getMyAnalytics(Authentication authentication) {
        String username = SecurityUtils.requireAuthenticatedUsername(authentication);
        return ResponseEntity.ok(analyticsService.getUserAnalytics(username));
    }

    @GetMapping("/{username}")
    public ResponseEntity<Map<String, Object>> getUserAnalytics(
            @PathVariable String username,
            Authentication authentication) {
        String principal = SecurityUtils.requireMatchingUsername(authentication, username);
        return ResponseEntity.ok(analyticsService.getUserAnalytics(principal));
    }
}
