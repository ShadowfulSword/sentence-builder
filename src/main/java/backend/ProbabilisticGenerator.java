/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * ProbabilisticGenerator Class
 *
 * Generates Markov-chain sentences from corpus bigram transition frequencies
 * stored in MySQL. Starting from a sanitized seed word, it iteratively samples
 * each subsequent word with probability proportional to its observed transition
 * weight until the target length is reached, a dead-end word is hit, or a
 * natural sentence-ending word appears after a minimum length threshold.
 * Exposes getTransitions() as a polymorphic hook so subclasses (such as
 * TemperatureGenerator) can reshape transition probabilities without rewriting
 * the sampling loop.
 *
 * Written by Gabriel Goble (GGG220000) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 30, 2026.
 * Updated by Andrew Park (AXP220253) for CS 4485.0W1, Sentence-Builder Project,
 * November 16, 2026.
 * Documentation updated by Gabriel Goble (GGG220000) on December 1, 2026 with
 * the assistance of an AI tool (Google Gemini). Prompt Used:
 *      "Audit the Java source files in the Sentence-Builder repository against Prof.
 *      John Cole's High-Level Language Documentation Standards (rules 1–10). For each
 *      file, identify missing or inaccurate module/method headers, single-character
 *      loop/index variables, and inline comments that describe what the code does rather
 *      than why, and rewrite the files with complete module headers, Javadoc input/output
 *      descriptions, searchable loop variable names, and 'why'-focused inline comments without
 *      altering functional behavior."
 ******************************************************************************/

package backend;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

public class ProbabilisticGenerator {
    // Sentinel string representing explicit sentence termination
    public static final String END = "";
    // Shared pseudo-random generator for weighted roulette-wheel word selection
    protected static final Random random = new Random();
    // Active DatabaseManager connection used to query word metadata and outgoing transitions
    protected DatabaseManager db = null;

    /**
     * Constructs a ProbabilisticGenerator using DatabaseManager's default connection settings.
     *
     * @throws RuntimeException If the default database connection cannot be established.
     */
    public ProbabilisticGenerator() {
        try {
            this.db = DatabaseManager.createDefault();
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Constructs a ProbabilisticGenerator sharing an existing DatabaseManager instance
     * (used by AppState to reuse the application's primary connection).
     *
     * @param db Active DatabaseManager connection.
     */
    public ProbabilisticGenerator(DatabaseManager db) {
        this.db = db;
    }

    public void setDatabaseManager(DatabaseManager db) {
        this.db = db;
    }

    /**
     * Selects a random next word following currentWord using fitness-proportionate
     * (roulette-wheel) sampling over the transition weights returned by getTransitions().
     *
     * @param currentWord The WordData representing the current word in the Markov chain.
     * @return The chosen next word, or null if db/currentWord is null or no transitions exist.
     * @DateWritten 10/29/2026 Updated: 11/15/2026
     * @author Gabriel Goble (GGG220000), Alex Chan, Andrew Park (AXP220253)
     */
    public String getRandomNextWord(WordData currentWord) {
        if (db == null || currentWord == null) {
            return null;
        }

        // Retrieve outgoing transitions (polymorphic hook allows subclasses to rescale weights)
        ArrayList<TransitionData> transitions = getTransitions(currentWord);
        if (transitions == null || transitions.isEmpty()) {
            return null;
        }

        // Sum all outgoing transition weights to establish the roulette-wheel range
        int totalFrequency = 0;
        for (TransitionData data : transitions) {
            totalFrequency += data.getFrequency();
        }
        if (totalFrequency <= 0) {
            return null;
        }

        // Pick a uniform random point in [0, totalFrequency) and subtract each candidate's
        // weight until the counter drops below zero so selection probability equals weight/total
        int randomWeight = random.nextInt(totalFrequency);
        String nextWord = "";
        for (TransitionData data : transitions) {
            nextWord = data.getNextWord();
            randomWeight -= data.getFrequency();
            if (randomWeight < 0) {
                break;
            }
        }

        return nextWord;
    }

    /**
     * Fetches raw bigram transitions following currentWord from the database.
     * Extracted as an overridable method so subclasses like TemperatureGenerator
     * can modify transition weights while reusing getRandomNextWord() and generateSentence().
     *
     * @param currentWord The WordData whose outgoing transitions are queried.
     * @return List of TransitionData objects starting from currentWord.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 11/06/2026
     */
    public ArrayList<TransitionData> getTransitions(WordData currentWord) {
        return db.getTransitions(currentWord.getWord());
    }

    /**
     * Generates a capitalized, period-terminated sentence of up to (sentenceLength + 1)
     * words starting from seedWord.
     *
     * @param seedWord       Initial word to begin the Markov chain (falls back to "it" if blank).
     * @param sentenceLength Maximum number of additional words to append after seedWord.
     * @return Generated sentence with leading capital letter and trailing period, or null if invalid.
     * @DateWritten 10/30/2026 Updated: 11/15/2026
     * @author Gabriel Goble (GGG220000), Andrew Park (AXP220253)
     */
    public String generateSentence(String seedWord, int sentenceLength) {
        if (db == null || seedWord == null) {
            return null;
        }

        // Normalize seedWord to a single lowercase token matching database vocabulary keys
        String currentWord = seedWord.strip().toLowerCase().split("\\s+")[0];

        // Default to a common starter pronoun if sanitization leaves the seed empty
        if (currentWord.isBlank()) {
            currentWord = "it";
        }

        List<String> words = new ArrayList<>();
        words.add(currentWord);

        // Iteratively extend the sentence up to sentenceLength additional words
        for (int wordNum = 0; wordNum < sentenceLength; wordNum++) {
            WordData wordData = db.getWordData(currentWord);
            if (wordData == null) {
                break;
            }

            // Sample next word; terminate early if the chain reaches a dead-end word
            String nextWord = getRandomNextWord(wordData);
            if (nextWord == null || nextWord.isEmpty()) {
                break;
            }

            words.add(nextWord);
            currentWord = nextWord;

            // Allow natural early termination once the sentence exceeds 6 words and lands
            // on a word that has been observed ending sentences in the training corpus
            WordData nextWordData = db.getWordData(currentWord);
            if (words.size() > 6 && nextWordData != null && nextWordData.getEndFrequency() > 0) {
                break;
            }
        }

        // Format raw token sequence with initial capitalization and terminal punctuation
        String joined = String.join(" ", words);
        return Character.toUpperCase(joined.charAt(0)) + joined.substring(1) + ".";
    }

    /**
     * Prints an alphabetically sorted diagnostic table of candidate word weights and
     * their share of the total weight pool to standard output.
     *
     * @param weights Map of candidate words to integer weights.
     */
    private static void printWeights(Map<String, Integer> weights) {
        int total = 0;
        // Clamp negative weights to zero when computing the denominator
        for (int weight : weights.values()) {
            total += Math.max(weight, 0);
        }

        List<String> keys = new ArrayList<>(weights.keySet());
        Collections.sort(keys);
        for (String key : keys) {
            int weight = weights.get(key);
            String label = key.isEmpty() ? "(end)" : key;
            System.out.printf("  %s  %d/%d%n", label, weight, total);
        }
    }
}