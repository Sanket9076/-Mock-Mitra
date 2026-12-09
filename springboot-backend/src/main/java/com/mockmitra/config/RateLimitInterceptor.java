package com.mockmitra.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.service.RateLimitService;
import com.mockmitra.service.RateLimitService.RateLimitDecision;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

@Component
public class RateLimitInterceptor implements HandlerInterceptor {

    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;
    private final int trustedProxyCount;
    private final int botIpRequestsPerMinute;
    private final int botGlobalRequestsPerMinute;

    public RateLimitInterceptor(
            RateLimitService rateLimitService,
            ObjectMapper objectMapper,
            @Value("${app.rate-limit.trusted-proxy-count:0}") int trustedProxyCount,
            @Value("${app.rate-limit.bot-ip-requests-per-minute:5}") int botIpRequestsPerMinute,
            @Value("${app.rate-limit.bot-global-requests-per-minute:30}") int botGlobalRequestsPerMinute) {
        this.rateLimitService = rateLimitService;
        this.objectMapper = objectMapper;
        this.trustedProxyCount = Math.max(0, trustedProxyCount);
        this.botIpRequestsPerMinute = Math.max(1, botIpRequestsPerMinute);
        this.botGlobalRequestsPerMinute = Math.max(1, botGlobalRequestsPerMinute);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        if (isBotChatRequest(request)) {
            return handleBotRateLimit(request, response);
        }

        String rateLimitKey = resolveAuthenticatedOrIpKey(request);
        RateLimitDecision decision = rateLimitService.checkAndConsume(rateLimitKey);
        if (decision.allowed()) {
            response.setHeader("X-RateLimit-Remaining", String.valueOf(decision.remaining()));
            return true;
        }

        return writeTooManyRequests(response, decision.retryAfterSeconds(),
                "Too many AI requests. Please wait " + decision.retryAfterSeconds() + " seconds before trying again.");
    }

    private boolean handleBotRateLimit(HttpServletRequest request, HttpServletResponse response) throws IOException {
        String clientIp = resolveClientIp(request);
        RateLimitDecision perIpDecision = rateLimitService.checkAndConsume("bot:ip:" + clientIp, botIpRequestsPerMinute);
        if (!perIpDecision.allowed()) {
            return writeTooManyRequests(response, perIpDecision.retryAfterSeconds(),
                    "Too many chatbot requests from this network. Please wait " + perIpDecision.retryAfterSeconds() + " seconds.");
        }

        RateLimitDecision globalDecision = rateLimitService.checkAndConsume("bot:global", botGlobalRequestsPerMinute);
        if (!globalDecision.allowed()) {
            return writeTooManyRequests(response, globalDecision.retryAfterSeconds(),
                    "Chatbot global capacity reached. Please wait " + globalDecision.retryAfterSeconds() + " seconds.");
        }

        long effectiveRemaining = Math.min(perIpDecision.remaining(), globalDecision.remaining());
        response.setHeader("X-RateLimit-Remaining", String.valueOf(effectiveRemaining));
        return true;
    }

    private boolean isBotChatRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith("/bot/chat");
    }

    private boolean writeTooManyRequests(HttpServletResponse response, long retryAfterSeconds, String message) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(Map.of(
                "error", message,
                "retryAfterSeconds", retryAfterSeconds
        )));
        return false;
    }

    private String resolveAuthenticatedOrIpKey(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !(auth instanceof AnonymousAuthenticationToken)) {
            return "user:" + auth.getName();
        }
        return "ip:" + resolveClientIp(request);
    }

    /**
     * Resolves the client IP using a trusted-proxy count instead of blindly trusting the left-most X-Forwarded-For entry.
     * When trustedProxyCount == 0, X-Forwarded-For is ignored and the TCP peer address is returned.
     */
    public String resolveClientIp(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        String fallbackIp = (remoteAddr != null && !remoteAddr.isBlank()) ? remoteAddr.trim() : "unknown";

        if (trustedProxyCount <= 0) {
            return fallbackIp;
        }

        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor == null || forwardedFor.isBlank()) {
            return fallbackIp;
        }

        List<String> hops = Arrays.stream(forwardedFor.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        if (hops.size() < trustedProxyCount) {
            return fallbackIp;
        }

        int clientIndex = hops.size() - trustedProxyCount;
        return hops.get(clientIndex);
    }
}
