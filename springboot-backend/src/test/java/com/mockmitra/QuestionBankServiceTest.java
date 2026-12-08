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
    void picksQuestionForAllFrontendTrackIdsIncludingAll() {
        assertTrue(service.pickQuestion("mern", List.of()).isPresent());
        assertTrue(service.pickQuestion("node", List.of()).isPresent());
        assertTrue(service.pickQuestion("java", List.of()).isPresent());
        assertTrue(service.pickQuestion("data-analyst", List.of()).isPresent());
        assertTrue(service.pickQuestion("all", List.of()).isPresent());
    }

    @Test
    void everySectionHasExactlyFifteenQuestionsWithTenEasyThreeMediumTwoHard() {
        for (String track : List.of("mern", "node", "java", "data-analyst", "all")) {
            List<BankQuestion> questions = service.getQuestionsForTrack(track);
            assertEquals(15, questions.size(), "Track " + track + " must have 15 questions");

            long easyCount = questions.stream().filter(q -> "Easy".equalsIgnoreCase(q.level())).count();
            long mediumCount = questions.stream().filter(q -> "Medium".equalsIgnoreCase(q.level())).count();
            long hardCount = questions.stream().filter(q -> "Hard".equalsIgnoreCase(q.level())).count();

            assertEquals(10, easyCount, "Track " + track + " must have 10 Easy questions");
            assertEquals(3, mediumCount, "Track " + track + " must have 3 Medium questions");
            assertEquals(2, hardCount, "Track " + track + " must have 2 Hard questions");
        }
    }

    @Test
    void filtersByDifficultyAndExcludesAlreadyAskedQuestions() {
        Optional<BankQuestion> easy = service.pickQuestion("all", "Easy", List.of());
        assertTrue(easy.isPresent());
        assertEquals("Easy", easy.get().level());

        Optional<BankQuestion> medium = service.pickQuestion("all", "Medium", List.of());
        assertTrue(medium.isPresent());
        assertEquals("Medium", medium.get().level());

        Optional<BankQuestion> hard = service.pickQuestion("all", "Hard", List.of());
        assertTrue(hard.isPresent());
        assertEquals("Hard", hard.get().level());

        Optional<BankQuestion> first = service.pickQuestion("java", List.of());
        assertTrue(first.isPresent());
        for (int i = 0; i < 10; i++) {
            Optional<BankQuestion> next = service.pickQuestion("java", List.of(first.get().question()));
            assertTrue(next.isPresent());
            assertNotEquals(first.get().question(), next.get().question());
        }
    }
}
