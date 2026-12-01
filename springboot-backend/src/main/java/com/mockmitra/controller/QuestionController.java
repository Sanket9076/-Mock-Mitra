package com.mockmitra.controller;

import com.mockmitra.model.Question;
import com.mockmitra.repository.QuestionRepository;
import org.springframework.http.HttpStatus;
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
@RequestMapping("/questions")
public class QuestionController {

    private final QuestionRepository questionRepository;

    public QuestionController(QuestionRepository questionRepository) {
        this.questionRepository = questionRepository;
    }

    @PostMapping("/add")
    public ResponseEntity<Map<String, String>> addQuestion(@RequestBody Question question) {
        if (question == null || question.getQuestion() == null || question.getQuestion().isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("error", "Question text is required"));
        }
        questionRepository.save(question);
        return ResponseEntity.ok(Map.of("msg", "New Question has been Added"));
    }

    @GetMapping("/get")
    public ResponseEntity<List<Question>> getQuestions(@RequestParam(required = false) String techStack) {
        List<Question> questions = (techStack != null && !techStack.isBlank())
                ? questionRepository.findByTechStackIgnoreCase(techStack.trim())
                : questionRepository.findAll();
        return ResponseEntity.ok(questions);
    }
}
