package com.mockmitra.controller;

import com.mockmitra.model.InterviewDtos.ChatRequest;
import com.mockmitra.service.AiService;
import com.mockmitra.service.AiUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/bot")
public class BotController {

    private static final Logger log = LoggerFactory.getLogger(BotController.class);

    private final AiService aiService;

    public BotController(AiService aiService) {
        this.aiService = aiService;
    }

    @PostMapping(value = "/chat", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> chat(@RequestBody ChatRequest request) {
        String prompt = request.prompt() != null ? request.prompt().trim() : "";
        if (prompt.isEmpty() || prompt.length() > 1500) {
            return ResponseEntity.badRequest()
                    .body("Prompt must be between 1 and 1500 characters.");
        }
        String history = (request.history() != null && !request.history().isBlank())
                ? request.history()
                : "No previous history.";

        String fullPrompt = """
                You are Mock Mitra AI, a professional technical interview assistant. Be concise, helpful, and encourage the user.
                History context:
                %s

                User: %s
                Assistant:""".formatted(history, prompt);

        try {
            String raw = aiService.callText(fullPrompt);
            String cleaned = raw.replaceFirst("(?i)^(Assistant|Bot):\\s*", "").trim();
            return ResponseEntity.ok(cleaned);
        } catch (AiUnavailableException e) {
            log.warn("Chatbot AI unavailable: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("AI assistant is temporarily busy or unavailable. Please try again in a moment.");
        } catch (Exception e) {
            log.error("Chatbot AI error: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body("AI assistant is temporarily busy or unavailable. Please try again in a moment.");
        }
    }
}
