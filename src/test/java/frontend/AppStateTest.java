/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * AppStateTest Class
 *
 * JUnit 5 unit tests for AppState in-memory data structures, corpus merging,
 * self-ingestion integration, WordData/TransitionData constructors, mock
 * sentence generation, and delegation to ProbabilisticGenerator and
 * TemperatureGenerator.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting November 3, 2026 with the assistance of an AI tool.
 * Prompt Used:
 *      "Write JUnit 5 unit tests in AppStateTest.java for our Sentence Builder
 *      JavaFX app's AppState class. Use @BeforeEach to initialize a fresh
 *      AppState for each test. Include tests that verify: (1) applyIngestedCorpus()
 *      adds the new CorpusItem to corpora and merges WordData and TransitionData
 *      into the observable words list and transitions map, (2) self-ingesting a
 *      sentence via CorpusRepository.ingestSentences(null, ...) and
 *      applyIngestedWords() correctly updates words and bigram transitions,
 *      (3) WordData and TransitionData constructors store their frequency fields
 *      properly, (4) generateMockSentence() returns a capitalized, period-ended
 *      sentence and falls back to starting with 'It' when given a null seed,
 *      and (5) generateSentence() falls back to mock generation offline and
 *      delegates to ProbabilisticGenerator and TemperatureGenerator when
 *      connected to TestDatabaseManager."
 * Revised by Oudom Pach (OTP220001) on 11/17/2026 (Issue #25: added generator
 * delegation and fallback test).
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package frontend;

import backend.Database.TransitionData;
import backend.Database.WordData;
import backend.Ingestion.CorpusRepository;
import frontend.state.AppState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class AppStateTest {

    // Fresh AppState instance isolated per test case
    private AppState state;

    /**
     * Initializes a clean AppState before each test so demo state mutations
     * never leak across test methods.
     */
    @BeforeEach
    void setUp() {
        state = new AppState();
    }

    /**
     * Verifies that applyIngestedCorpus() appends the imported file record and
     * merges word frequencies and bigram transitions into observable state.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    @Test
    void testApplyIngestedCorpusMergesWordsAndTransitions() {
        WordData w1 = new WordData("whale", 10, 3, 2);
        WordData w2 = new WordData("ocean", 5, 1, 1);
        TransitionData t1 = new TransitionData("whale", "ocean", 4);

        int initialCorporaSize = state.getCorpora().size();
        state.applyIngestedCorpus("Moby Dick Test", 15, 1024, List.of(w1, w2), List.of(t1));

        assertEquals(initialCorporaSize + 1, state.getCorpora().size());
        assertEquals("Moby Dick Test", state.getCorpora().get(0).file());

        // Verify words list contains "whale" and "ocean" with at least their ingested totals
        assertTrue(state.getWords().stream().anyMatch(w -> w.text().equals("whale") && w.total() >= 10));
        assertTrue(state.getWords().stream().anyMatch(w -> w.text().equals("ocean") && w.total() >= 5));

        // Verify transition map contains whale -> ocean
        assertTrue(state.getTransitions().containsKey("whale"));
        assertEquals(4, state.getTransitions().get("whale").get("ocean"));
    }

    /**
     * Verifies that self-ingesting an in-memory sentence via CorpusRepository
     * and applyIngestedWords() updates observable words and transitions.
     *
     * @throws SQLException If sentence ingestion encounters a SQL error.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    @Test
    void testSelfIngestSentenceUpdatesWordsAndTransitions() throws SQLException {
        List<String> sentence = List.of("Whales swim fast.");

        // Updated after reworking selfIngest to delegate tokenization to CorpusRepository
        CorpusRepository.SentanceResult result = CorpusRepository.ingestSentences(null, sentence);
        state.applyIngestedWords(result.words(), result.transitions());
        assertEquals(3, result.totalWords());

        assertTrue(state.getWords().stream().anyMatch(w -> w.text().equals("whales")));
        assertTrue(state.getWords().stream().anyMatch(w -> w.text().equals("swim")));
        assertTrue(state.getWords().stream().anyMatch(w -> w.text().equals("fast")));

        assertTrue(state.getTransitions().containsKey("whales"));
        assertTrue(state.getTransitions().get("whales").containsKey("swim"));
    }

    /**
     * Verifies that WordData and TransitionData constructors store frequency
     * and word fields accurately.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    @Test
    void testWordDataAndTransitionDataConstructors() {
        WordData word = new WordData("ship", 15, 4, 3);
        assertEquals("ship", word.getWord());
        assertEquals(15, word.getTotalFrequency());
        assertEquals(4, word.getStartFrequency());
        assertEquals(3, word.getEndFrequency());

        TransitionData transition = new TransitionData("great", "white", 8);
        assertEquals("great", transition.getWord());
        assertEquals("white", transition.getNextWord());
        assertEquals(8, transition.getFrequency());
    }

    /**
     * Verifies that generateMockSentence() formats capitalized, period-ended
     * sentences for valid seeds and defaults to "It" when given a null seed.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    @Test
    void testGenerateMockSentenceProducesValidSentence() {
        WordData w1 = new WordData("whale", 10, 5, 0);
        WordData w2 = new WordData("ocean", 5, 0, 5);
        TransitionData t1 = new TransitionData("whale", "ocean", 4);
        state.applyIngestedCorpus("Test Corpus", 15, 1024, List.of(w1, w2), List.of(t1));

        String sentence = state.generateMockSentence("whale", true);
        assertNotNull(sentence);
        assertTrue(sentence.startsWith("Whale"));
        assertTrue(sentence.endsWith("."));

        // Null or empty seed must fall back to the default starter "It"
        String defaultSentence = state.generateMockSentence(null, true);
        assertNotNull(defaultSentence);
        assertTrue(defaultSentence.startsWith("It"));
        assertTrue(defaultSentence.endsWith("."));
    }

    /**
     * Issue #25: Verifies that generateSentence() falls back to offline mock
     * generation when disconnected and delegates to ProbabilisticGenerator and
     * TemperatureGenerator when a DatabaseManager is attached.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGenerateSentenceDelegationAndFallback() {
        // When database is disconnected, generateSentence should fallback gracefully to mock generation
        String sentenceFallbackProb = state.generateSentence("whale", false, 1.0f);
        assertNotNull(sentenceFallbackProb);
        assertTrue(sentenceFallbackProb.startsWith("Whale"));
        assertTrue(sentenceFallbackProb.endsWith("."));

        String sentenceFallbackTemp = state.generateSentence("whale", true, 0.5f);
        assertNotNull(sentenceFallbackTemp);
        assertTrue(sentenceFallbackTemp.startsWith("Whale"));
        assertTrue(sentenceFallbackTemp.endsWith("."));

        // Attach an in-memory TestDatabaseManager to exercise live DB-backed generator delegation
        backend.TestDatabaseManager testDb = new backend.TestDatabaseManager();
        testDb.addWord(new WordData("whale", 10, 5, 0));
        testDb.addWord(new WordData("ocean", 5, 0, 5));
        testDb.addTransition("whale", "ocean", 4);

        state.setDatabaseManager(testDb);
        String sentenceDb = state.generateSentence("whale", false, 1.0f);
        assertNotNull(sentenceDb);
        assertTrue(sentenceDb.startsWith("Whale"));
        assertTrue(sentenceDb.endsWith("."));

        String sentenceDbTemp = state.generateSentence("whale", true, 0.0001f);
        assertNotNull(sentenceDbTemp);
        assertTrue(sentenceDbTemp.startsWith("Whale"));
        assertTrue(sentenceDbTemp.endsWith("."));
    }
}
