/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * ProbabilisticGeneratorTest Class
 *
 * JUnit 5 unit tests validating ProbabilisticGenerator's roulette-wheel sampling
 * distribution, deterministic single-transition selection, null/dead-end safety,
 * seed word sanitization, capitalization/period formatting, natural termination
 * after six words, and maximum sentence-length bounds.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting November 17, 2026 (Issue #25) with the assistance of an AI tool.
 * Prompt Used:
 *      "Write JUnit 5 unit tests in ProbabilisticGeneratorTest.java for
 *      backend.ProbabilisticGenerator using TestDatabaseManager (Issue #25).
 *      Test that transition probabilities sum to 1.0, that sampling 10,000 times
 *      with 80/20 weights matches the expected ratios within a +/- 3%
 *      tolerance, and that a single transition is picked deterministically. Also
 *      verify edge cases (null WordData, word with no transitions, 0-frequency
 *      transition, and null DatabaseManager), sentence formatting (capitalized
 *      first letter and trailing period), natural sentence ending only after
 *      more than 6 words when reaching a word with end_frequency > 0, max
 *      sentence length enforcement on a word cycle, seed word sanitization
 *      (null/blank defaulting to 'it' and multi-word seeds using only the first
 *      word), and clean termination on dead-end words."
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend;

import backend.Database.TransitionData;
import backend.Database.WordData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

public class ProbabilisticGeneratorTest {

    // In-memory test double isolating generator logic from MySQL
    private TestDatabaseManager db;
    // Generator instance under test
    private ProbabilisticGenerator generator;

    /**
     * Creates a fresh TestDatabaseManager and ProbabilisticGenerator before
     * each test case so fixture state does not bleed between tests.
     */
    @BeforeEach
    void setUp() {
        db = new TestDatabaseManager();
        generator = new ProbabilisticGenerator(db);
    }

    /**
     * Issue #25: Confirms that transition probabilities sum correctly to 1.0 (100%).
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testTransitionProbabilitiesSumToOne() {
        WordData currentWord = new WordData("the", 100, 20, 0);
        db.addWord(currentWord);
        db.addTransition("the", "cat", 50);
        db.addTransition("the", "dog", 30);
        db.addTransition("the", "bird", 20);

        ArrayList<TransitionData> transitions = db.getTransitions("the");
        assertNotNull(transitions);
        assertEquals(3, transitions.size());

        int totalFrequency = transitions.stream().mapToInt(TransitionData::getFrequency).sum();
        assertEquals(100, totalFrequency);

        double probabilitySum = 0.0;
        for (TransitionData t : transitions) {
            double probability = (double) t.getFrequency() / totalFrequency;
            assertTrue(probability > 0.0 && probability <= 1.0);
            probabilitySum += probability;
        }

        assertEquals(1.0, probabilitySum, 1e-6, "Transition probabilities must sum to 1.0");
    }

    /**
     * Issue #25: Validates that next-word selection statistically adheres to transition weights.
     * Given transitions of 80% and 20%, sampling 10,000 words should select words within +/- 3% tolerance.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testProbabilisticSelectionMatchesRelativeWeights() {
        WordData currentWord = new WordData("quick", 100, 10, 0);
        db.addWord(currentWord);
        db.addTransition("quick", "brown", 80);
        db.addTransition("quick", "silver", 20);

        int sampleSize = 10_000;
        Map<String, Integer> counts = new HashMap<>();

        for (int i = 0; i < sampleSize; i++) {
            String selected = generator.getRandomNextWord(currentWord);
            assertNotNull(selected);
            counts.merge(selected, 1, Integer::sum);
        }

        assertEquals(sampleSize, counts.getOrDefault("brown", 0) + counts.getOrDefault("silver", 0));

        double brownPct = (double) counts.get("brown") / sampleSize;
        double silverPct = (double) counts.get("silver") / sampleSize;

        assertEquals(0.80, brownPct, 0.03, "Option with weight 80 should be chosen ~80% of the time (+/- 3%)");
        assertEquals(0.20, silverPct, 0.03, "Option with weight 20 should be chosen ~20% of the time (+/- 3%)");
    }

    /**
     * Verifies that when only one follower transition exists, it is selected
     * deterministically 100% of the time.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testSingleTransitionIsDeterministic() {
        WordData word = new WordData("unique", 15, 2, 0);
        db.addWord(word);
        db.addTransition("unique", "path", 15);

        for (int i = 0; i < 100; i++) {
            String selected = generator.getRandomNextWord(word);
            assertEquals("path", selected);
        }
    }

    /**
     * Verifies safe null handling across edge cases (null word, missing
     * transitions, zero frequency, and null DatabaseManager).
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testEdgeCasesReturnNullSafely() {
        // Null currentWord must return null rather than throwing
        assertNull(generator.getRandomNextWord(null));

        // Word with no outgoing transitions in the database
        WordData isolatedWord = new WordData("isolated", 5, 0, 5);
        db.addWord(isolatedWord);
        assertNull(generator.getRandomNextWord(isolatedWord));

        // Word whose total outgoing transition frequency is 0
        WordData zeroFreqWord = new WordData("zero", 1, 0, 0);
        db.addWord(zeroFreqWord);
        db.addTransition("zero", "nowhere", 0);
        assertNull(generator.getRandomNextWord(zeroFreqWord));

        // Generator with a null DatabaseManager must return null safely
        generator.setDatabaseManager(null);
        assertNull(generator.getRandomNextWord(isolatedWord));
        assertNull(generator.generateSentence("seed", 10));
    }

    /**
     * Verifies sentence formatting: initial capital letter, trailing period,
     * and space-joined token sequence.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGenerateSentenceFormattingAndPunctuation() {
        db.addWord(new WordData("the", 5, 5, 0));
        db.addWord(new WordData("sun", 5, 0, 0));
        db.addWord(new WordData("rises", 5, 0, 5));

        db.addTransition("the", "sun", 5);
        db.addTransition("sun", "rises", 5);

        String sentence = generator.generateSentence("the", 5);

        assertNotNull(sentence);
        assertTrue(Character.isUpperCase(sentence.charAt(0)), "First character should be capitalized");
        assertTrue(sentence.endsWith("."), "Sentence should end with a period");
        assertEquals("The sun rises.", sentence);
    }

    /**
     * Verifies natural sentence termination: generation continues past early
     * end-words until sentence length exceeds 6 words, then stops on the first
     * word with end_frequency > 0.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGenerateSentenceNaturalTerminationAfterSixWords() {
        // Build an 8-word linear chain where word 4 ("four") and word 7 ("seven") have end_frequency > 0
        String[] chain = {"one", "two", "three", "four", "five", "six", "seven", "eight"};
        for (int i = 0; i < chain.length; i++) {
            int endFreq = (i == 3 || i == 6) ? 5 : 0;
            db.addWord(new WordData(chain[i], 10, i == 0 ? 10 : 0, endFreq));
            if (i < chain.length - 1) {
                db.addTransition(chain[i], chain[i + 1], 10);
            }
        }

        // Request up to 20 words so only natural termination controls stopping
        String sentence = generator.generateSentence("one", 20);

        // At "four" (size 4), size <= 6 so it must continue; at "seven" (size 7), size > 6 and endFrequency > 0 so it stops
        assertNotNull(sentence);
        assertEquals("One two three four five six seven.", sentence);
    }

    /**
     * Verifies that sentence generation respects the maximum length parameter
     * when cycling through words that never mark sentence endings.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGenerateSentenceRespectsMaximumLength() {
        // Cycle indefinitely between "tick" and "tock" with 0 end frequency
        db.addWord(new WordData("tick", 10, 0, 0));
        db.addWord(new WordData("tock", 10, 0, 0));
        db.addTransition("tick", "tock", 10);
        db.addTransition("tock", "tick", 10);

        int maxAdditionalWords = 4;
        String sentence = generator.generateSentence("tick", maxAdditionalWords);

        // Total words = seed word (1) + maxAdditionalWords (4) = 5 words
        String[] tokens = sentence.replace(".", "").split("\\s+");
        assertEquals(5, tokens.length);
    }

    /**
     * Verifies seed word sanitization: null seed returns null, blank seeds
     * default to "it", and multi-word seeds retain only the first token.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testSeedWordSanitization() {
        db.addWord(new WordData("it", 5, 5, 0));
        db.addWord(new WordData("hello", 5, 5, 0));

        // Null seed must return null safely per generateSentence() guard
        String sentenceNull = generator.generateSentence(null, 0);
        assertNull(sentenceNull);

        // Blank seed must default to "it"
        String sentenceBlank = generator.generateSentence("   ", 0);
        assertEquals("It.", sentenceBlank);

        // Multi-word seed uses only the first whitespace-delimited token
        String sentenceMulti = generator.generateSentence("hello world again", 0);
        assertEquals("Hello.", sentenceMulti);
    }

    /**
     * Verifies that generation stops cleanly without throwing when reaching a
     * dead-end word that has no outgoing transitions.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testDeadEndTermination() {
        db.addWord(new WordData("start", 5, 5, 0));
        db.addWord(new WordData("deadend", 5, 0, 0));
        db.addTransition("start", "deadend", 5);

        // "deadend" has no outgoing transitions, so generation should terminate cleanly here
        String sentence = generator.generateSentence("start", 10);
        assertNotNull(sentence);
        assertEquals("Start deadend.", sentence);
    }
}
