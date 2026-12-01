package com.mockmitra;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mockmitra.service.QuestionBankService;
import com.mockmitra.service.QuestionBankService.BankQuestion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class QuestionBankServiceTest {

    private QuestionBankService service;

    @BeforeEach
    void setUp() {
        service = new QuestionBankService(new ObjectMapper());
        service.loadQuestionBank();
    }

    @Test
    void picksQuestionForAllFrontendTrackIds() {
        assertTrue(service.pickQuestion("mern", List.of()).isPresent());
        assertTrue(service.pickQuestion("node", List.of()).isPresent());
        assertTrue(service.pickQuestion("java", List.of()).isPresent());
        assertTrue(service.pickQuestion("data-analyst", List.of()).isPresent());
    }

    @Test
    void excludesAlreadyAskedQuestions() {
        Optional<BankQuestion> first = service.pickQuestion("java", List.of());
        assertTrue(first.isPresent());

        for (int i = 0; i < 10; i++) {
            Optional<BankQuestion> next = service.pickQuestion("java", List.of(first.get().question()));
            assertTrue(next.isPresent());
            assertNotEquals(first.get().question(), next.get().question());
        }
    }
}
