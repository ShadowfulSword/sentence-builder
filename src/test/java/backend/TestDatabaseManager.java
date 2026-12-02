/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * TestDatabaseManager Class
 *
 * In-memory test double extending DatabaseManager to supply word metadata and
 * bigram transition data to ProbabilisticGenerator, TemperatureGenerator, and
 * AppState unit tests without requiring a live MySQL server.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting November 17, 2026 (Issue #25) with the assistance of an AI tool.
 * Prompt Used:
 *      "Create an in-memory test double class TestDatabaseManager extending
 *      backend.Database.DatabaseManager (using its protected no-arg
 *      constructor) so I can write unit tests for ProbabilisticGenerator and
 *      TemperatureGenerator without needing a running MySQL database (Issue #25).
 *      Store WordData and TransitionData in HashMaps with helper methods
 *      addWord(WordData) and addTransition(fromWord, nextWord, frequency), and
 *      override getWordData() and getTransitions(). Make sure getTransitions()
 *      returns null if a word has no transitions and returns defensive copies of
 *      TransitionData so TemperatureGenerator mutating frequencies doesn't
 *      corrupt the test data."
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TestDatabaseManager extends DatabaseManager {
    // In-memory vocabulary lookup keyed by lowercase word string
    private final Map<String, WordData> words = new HashMap<>();
    // In-memory adjacency list mapping source word to outgoing transition entries
    private final Map<String, List<TransitionData>> transitions = new HashMap<>();

    /**
     * Constructs an offline TestDatabaseManager backed solely by in-memory maps.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    public TestDatabaseManager() {
        super();
    }

    /**
     * Registers or replaces a WordData entry in the in-memory vocabulary fixture.
     *
     * @param word WordData object to store for subsequent getWordData() queries.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    public void addWord(WordData word) {
        words.put(word.getWord(), word);
    }

    /**
     * Appends a bigram transition fixture entry from fromWord to nextWord.
     *
     * @param fromWord  Preceding word in the bigram pair.
     * @param nextWord  Following word in the bigram pair.
     * @param frequency Observed transition weight between the two words.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    public void addTransition(String fromWord, String nextWord, int frequency) {
        transitions.computeIfAbsent(fromWord, k -> new ArrayList<>())
                .add(new TransitionData(fromWord, nextWord, frequency));
    }

    /**
     * Retrieves the stored WordData fixture for the given word.
     *
     * @param word Lowercase word key to look up.
     * @return Matching WordData, or null if not registered in the fixture.
     */
    @Override
    public WordData getWordData(String word) {
        return words.get(word);
    }

    /**
     * Returns defensive copies of all outgoing transitions for from_word so
     * callers such as TemperatureGenerator can mutate weights without altering
     * the backing test fixture.
     *
     * @param from_word Preceding word whose outgoing transitions are requested.
     * @return List of copied TransitionData entries, or null if none exist.
     */
    @Override
    public ArrayList<TransitionData> getTransitions(String from_word) {
        List<TransitionData> list = transitions.get(from_word);
        if (list == null) {
            return null;
        }
        // Return defensive copies so tests and generators can modify frequencies without corrupting backing state
        ArrayList<TransitionData> copy = new ArrayList<>();
        for (TransitionData t : list) {
            copy.add(new TransitionData(t.getWord(), t.getNextWord(), t.getFrequency()));
        }
        return copy;
    }
}
