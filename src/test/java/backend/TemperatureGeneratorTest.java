/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * TemperatureGeneratorTest Class
 *
 * JUnit 5 unit tests validating TemperatureGenerator's temperature getter/setter,
 * deterministic greedy decoding at T <= 1e-4, normalized probability summation
 * across temperature regimes, distribution flattening at high temperature
 * (T > 1.0), sharpening at low temperature (1e-4 < T < 1.0), deterministic
 * sentence generation in greedy mode, and null/empty boundary handling.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting November 17, 2026 (Issue #25) with the assistance of an AI tool.
 * Prompt Used:
 *      "Write JUnit 5 unit tests in TemperatureGeneratorTest.java for
 *      backend.TemperatureGenerator using TestDatabaseManager (Issue #25).
 *      Include tests for: default temperature (1.0) and getter/setter behavior,
 *      deterministic greedy mode when temperature <= 1e-4 (e.g. 0.00005f over
 *      500 samples always picking the top transition), scaled transition
 *      probabilities summing to 1.0 across temperatures {0.2, 0.7, 1.0, 1.5,
 *      2.5}, high temperature (2.5 vs 1.0 over 10,000 samples) increasing
 *      rare-word selection, low temperature (0.3 vs 1.0 over 10,000 samples)
 *      sharpening selection toward the dominant word, deterministic sentence
 *      generation at 0.00001f, and null or empty-transition handling."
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

public class TemperatureGeneratorTest {

    // In-memory test double isolating temperature scaling tests from MySQL
    private TestDatabaseManager db;
    // Generator instance under test
    private TemperatureGenerator generator;

    /**
     * Initializes a fresh TestDatabaseManager and TemperatureGenerator before
     * each test method so temperature state never leaks across tests.
     */
    @BeforeEach
    void setUp() {
        db = new TestDatabaseManager();
        generator = new TemperatureGenerator(db);
    }

    /**
     * Verifies that the initial default temperature is 1.0 and that
     * setTemperature() updates the value returned by getTemperature().
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testTemperatureGetterAndSetter() {
        assertEquals(1.0f, generator.getTemperature(), 1e-6);

        generator.setTemperature(0.5f);
        assertEquals(0.5f, generator.getTemperature(), 1e-6);

        generator.setTemperature(2.0f);
        assertEquals(2.0f, generator.getTemperature(), 1e-6);
    }

    /**
     * Issue #25: Verifies greedy mode at T <= 1e-4.
     * When temperature is sufficiently low, TemperatureGenerator must
     * deterministically select the highest-frequency follower 100% of the time.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGreedySelectionAtExtremelyLowTemperature() {
        WordData word = new WordData("choose", 100, 10, 0);
        db.addWord(word);
        // "primary" holds the highest weight (60%), ahead of "secondary" (30%) and "tertiary" (10%)
        db.addTransition("choose", "primary", 60);
        db.addTransition("choose", "secondary", 30);
        db.addTransition("choose", "tertiary", 10);

        // Set below the 1e-4 threshold to activate deterministic greedy decoding
        generator.setTemperature(0.00005f);

        // Sample 500 times: under greedy mode, "primary" must be selected every time
        for (int i = 0; i < 500; i++) {
            String selected = generator.getRandomNextWord(word);
            assertEquals("primary", selected, "Greedy mode must always pick the highest frequency candidate");
        }
    }

    /**
     * Issue #25: Validates that rescaled transition weights remain positive and
     * normalize cleanly to a probability sum of 1.0 across multiple temperatures.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testTemperatureProbabilitiesSumToOne() {
        WordData word = new WordData("base", 100, 10, 0);
        db.addWord(word);
        db.addTransition("base", "optionA", 50);
        db.addTransition("base", "optionB", 30);
        db.addTransition("base", "optionC", 20);

        float[] testTemperatures = {0.2f, 0.7f, 1.0f, 1.5f, 2.5f};

        for (float temp : testTemperatures) {
            generator.setTemperature(temp);

            // Subclass test harness exposes super.getTransitions() to inspect rescaled weights directly
            TemperatureGenerator testGen = new TemperatureGenerator(db) {
                @Override
                public ArrayList<TransitionData> getTransitions(WordData w) {
                    return super.getTransitions(w);
                }
            };
            testGen.setTemperature(temp);

            ArrayList<TransitionData> scaled = testGen.getTransitions(word);
            assertNotNull(scaled);
            assertEquals(3, scaled.size());

            int totalFreq = scaled.stream().mapToInt(TransitionData::getFrequency).sum();
            assertTrue(totalFreq > 0, "Total frequency must be positive");

            double probSum = 0.0;
            for (TransitionData t : scaled) {
                assertTrue(t.getFrequency() >= 1, "Scaled frequency must be at least 1");
                double prob = (double) t.getFrequency() / totalFreq;
                probSum += prob;
            }

            assertEquals(1.0, probSum, 1e-6, "Probabilities must sum to 1.0 for temperature " + temp);
        }
    }

    /**
     * Validates that increasing temperature (T > 1.0) flattens the probability
     * distribution, boosting the selection rate of lower-frequency words compared
     * to the baseline T = 1.0 distribution.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testHighTemperatureFlattensDistribution() {
        WordData word = new WordData("path", 100, 10, 0);
        db.addWord(word);
        db.addTransition("path", "frequent", 80);
        db.addTransition("path", "infrequent", 20);

        int sampleSize = 10_000;

        // Measure baseline selection rate (~20%) at T = 1.0
        generator.setTemperature(1.0f);
        int infrequentBaseCount = 0;
        for (int i = 0; i < sampleSize; i++) {
            if ("infrequent".equals(generator.getRandomNextWord(word))) {
                infrequentBaseCount++;
            }
        }
        double baseRate = (double) infrequentBaseCount / sampleSize;

        // Measure flattened selection rate at T = 2.5
        generator.setTemperature(2.5f);
        int infrequentHighCount = 0;
        for (int i = 0; i < sampleSize; i++) {
            if ("infrequent".equals(generator.getRandomNextWord(word))) {
                infrequentHighCount++;
            }
        }
        double highRate = (double) infrequentHighCount / sampleSize;

        assertTrue(highRate > baseRate + 0.05,
                String.format("High temperature (%.2f) should increase rare word rate compared to base (%.2f)", highRate, baseRate));
    }

    /**
     * Validates that lowering temperature (1e-4 < T < 1.0) sharpens the
     * probability distribution, concentrating selection on the dominant word
     * compared to T = 1.0.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testLowTemperatureSharpensDistribution() {
        WordData word = new WordData("lead", 100, 10, 0);
        db.addWord(word);
        db.addTransition("lead", "dominant", 70);
        db.addTransition("lead", "secondary", 30);

        int sampleSize = 10_000;

        // Measure baseline selection rate (~70%) at T = 1.0
        generator.setTemperature(1.0f);
        int dominantBaseCount = 0;
        for (int i = 0; i < sampleSize; i++) {
            if ("dominant".equals(generator.getRandomNextWord(word))) {
                dominantBaseCount++;
            }
        }
        double baseDominantRate = (double) dominantBaseCount / sampleSize;

        // Measure sharpened selection rate at T = 0.3
        generator.setTemperature(0.3f);
        int dominantLowCount = 0;
        for (int i = 0; i < sampleSize; i++) {
            if ("dominant".equals(generator.getRandomNextWord(word))) {
                dominantLowCount++;
            }
        }
        double lowDominantRate = (double) dominantLowCount / sampleSize;

        assertTrue(lowDominantRate > baseDominantRate + 0.10,
                String.format("Low temperature (%.2f) should increase dominant word rate compared to base (%.2f)", lowDominantRate, baseDominantRate));
    }

    /**
     * Verifies deterministic sentence generation when greedy temperature
     * (T <= 1e-4) is applied.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testGreedyTemperatureProducesDeterministicSentences() {
        db.addWord(new WordData("the", 10, 10, 0));
        db.addWord(new WordData("cat", 10, 0, 0));
        db.addWord(new WordData("sat", 10, 0, 10));

        db.addTransition("the", "cat", 8);
        db.addTransition("the", "dog", 2);

        db.addTransition("cat", "sat", 9);
        db.addTransition("cat", "ran", 1);

        generator.setTemperature(0.00001f);

        String firstRun = generator.generateSentence("the", 5);
        for (int i = 0; i < 20; i++) {
            String subsequentRun = generator.generateSentence("the", 5);
            assertEquals(firstRun, subsequentRun, "Greedy temperature sentence generation must be 100% deterministic");
        }
    }

    /**
     * Verifies safe null and empty-transition handling in TemperatureGenerator.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    @Test
    void testNullAndEmptyHandling() {
        assertNull(generator.getRandomNextWord(null));

        WordData noTransitions = new WordData("empty", 5, 0, 0);
        db.addWord(noTransitions);
        assertNull(generator.getRandomNextWord(noTransitions));

        generator.setDatabaseManager(null);
        assertNull(generator.getRandomNextWord(noTransitions));
        assertNull(generator.generateSentence("it", 5));
    }
}
