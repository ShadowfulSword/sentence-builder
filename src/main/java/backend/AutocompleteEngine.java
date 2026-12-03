/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * AutocompleteEngine Class
 *
 * ****************************FILE NOT IN USE**********************************
 * Due to deadlines and this functionality being outside what's required, this
 * class is never referenced and is not integrated into the front end.
 *
 * Provides context-aware predictive word completions for the text editor.
 * Queries the database for stored vocabulary words matching the user's typed
 * prefix, boosts candidates that directly follow the preceding word in the
 * corpus Markov transitions, and ranks suggestions by contextual transition
 * frequency first and global word frequency second.
 *
 * Written for CS 4485.0W1, Sentence-Builder Project, starting November 12, 2026.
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AutocompleteEngine {
    // Default maximum number of ranked suggestions returned to the UI popup
    public static final int DEFAULT_LIMIT = 5;
    // Wider SQL prefix-query pool fetched before ranking so rare contextual followers
    // are not truncated before pair-frequency boosting runs
    private static final int CANDIDATE_POOL = 50;

    // Active database connection used to query prefix matches and bigram transitions
    private final DatabaseManager db;

    /**
     * Constructs an AutocompleteEngine backed by the given DatabaseManager.
     *
     * @param db Active DatabaseManager used for vocabulary and transition lookups.
     * @DateWritten 11/12/2026
     */
    public AutocompleteEngine(DatabaseManager db) {
        this.db = db;
    }

    /**
     * Returns up to DEFAULT_LIMIT (5) ranked word completions for the current prefix.
     *
     * @param previousWord The completed word preceding the word being typed, or blank at sentence start.
     * @param typedPrefix  The characters typed so far for the current word.
     * @return Ordered list of Suggestion objects, most likely completion first.
     * @throws SQLException If a database query fails.
     * @DateWritten 11/12/2026
     */
    public List<Suggestion> getSuggestions(String previousWord, String typedPrefix) throws SQLException {
        return getSuggestions(previousWord, typedPrefix, DEFAULT_LIMIT);
    }

    /**
     * Finds stored vocabulary words matching the typed prefix and ranks them.
     * Candidates seen immediately after previousWord in the corpus are ranked ahead
     * of prefix-only matches (ordered by bigram frequency), followed by non-contextual
     * matches ordered by global corpus frequency and alphabetical tie-breaking.
     *
     * @param previousWord The completed word before the word being typed, or blank when unavailable.
     * @param typedPrefix  The characters typed so far for the current word.
     * @param limit        Maximum number of completions to return (falls back to DEFAULT_LIMIT if <= 0).
     * @return Ordered list of Suggestion objects, most likely completion first.
     * @throws SQLException If a database query fails.
     * @DateWritten 11/12/2026
     */
    public List<Suggestion> getSuggestions(String previousWord, String typedPrefix, int limit) throws SQLException {
        if (db == null) {
            return new ArrayList<>();
        }

        int menuSize = limit <= 0 ? DEFAULT_LIMIT : limit;

        // Strip punctuation/whitespace so prefix queries match how corpus words are stored
        String prefix = wordCharacters(typedPrefix);
        if (prefix.isEmpty()) {
            return new ArrayList<>();
        }

        // Fetch a wider candidate pool than menuSize so high-relevance contextual followers
        // with lower global frequency are still included before ranking
        int pool = Math.max(menuSize, CANDIDATE_POOL);
        List<WordData> matches = db.findWordsByPrefix(toLikePattern(prefix), pool);

        // Lookup bigram transition counts for followers of previousWord that start with prefix
        Map<String, Integer> followCounts = followCounts(wordCharacters(previousWord), prefix);

        List<Suggestion> ranked = new ArrayList<>();
        Map<String, WordData> byWord = new HashMap<>();
        for (WordData match : matches) {
            byWord.put(match.getWord(), match);
        }

        // Explicitly load any contextual follower omitted from the top-N global prefix pool
        // so valid bigram completions are never lost
        for (String follower : followCounts.keySet()) {
            if (!byWord.containsKey(follower)) {
                WordData data = db.getWordData(follower);
                if (data != null) {
                    byWord.put(follower, data);
                }
            }
        }

        // Wrap each candidate in a Suggestion weighted by bigram frequency (if contextual)
        // or global word frequency (if prefix-only)
        for (WordData match : byWord.values()) {
            Integer pairCount = followCounts.get(match.getWord());
            if (pairCount != null) {
                ranked.add(new Suggestion(match.getWord(), pairCount, true));
            } else {
                ranked.add(new Suggestion(match.getWord(), match.getTotalFrequency(), false));
            }
        }

        // Sort contextual matches first, then descending by weight, then alphabetically for determinism
        ranked.sort((left, right) -> {
            if (left.followsPreviousWord() != right.followsPreviousWord()) {
                return left.followsPreviousWord() ? -1 : 1;
            }
            int byWeight = Integer.compare(right.getWeight(), left.getWeight());
            if (byWeight != 0) {
                return byWeight;
            }
            return left.getWord().compareTo(right.getWord());
        });

        if (ranked.size() <= menuSize) {
            return ranked;
        }
        return new ArrayList<>(ranked.subList(0, menuSize));
    }

    /**
     * Immutable ranking entry representing one autocomplete candidate, its ranking
     * weight, and whether that weight came from a bigram transition off previousWord.
     *
     * @DateWritten 11/12/2026
     */
    public static class Suggestion {
        private final String word;
        private final int weight;
        private final boolean followsPreviousWord;

        /**
         * Constructs a ranked autocomplete Suggestion.
         *
         * @param word                The candidate completion word.
         * @param weight              Bigram frequency (if contextual) or global frequency.
         * @param followsPreviousWord True if this word directly followed previousWord in the corpus.
         */
        public Suggestion(String word, int weight, boolean followsPreviousWord) {
            this.word = word;
            this.weight = weight;
            this.followsPreviousWord = followsPreviousWord;
        }

        public String getWord() {
            return word;
        }

        public int getWeight() {
            return weight;
        }

        public boolean followsPreviousWord() {
            return followsPreviousWord;
        }
    }

    /**
     * Retrieves outgoing transition frequencies from previousWord filtered to next-words
     * starting with prefix.
     *
     * @param previousWord Sanitized preceding word, or empty string if at sentence start.
     * @param prefix       Sanitized lowercase prefix typed by the user.
     * @return Map of matching follower words to their transition frequencies.
     * @DateWritten 11/12/2026
     */
    private Map<String, Integer> followCounts(String previousWord, String prefix) {
        if (previousWord.isEmpty()) {
            return Collections.emptyMap();
        }

        ArrayList<TransitionData> transitions = db.getTransitions(previousWord);
        if (transitions == null || transitions.isEmpty()) {
            return Collections.emptyMap();
        }

        // Retain only transitions whose target word begins with the user's typed prefix
        Map<String, Integer> counts = new HashMap<>();
        for (TransitionData transition : transitions) {
            String next = transition.getNextWord();
            if (next != null && next.startsWith(prefix)) {
                counts.put(next, transition.getFrequency());
            }
        }
        return counts;
    }

    /**
     * Strips non-alphanumeric characters and converts to lowercase so user input
     * matches the normalized vocabulary keys stored during ingestion.
     *
     * @param text Raw user input string.
     * @return Lowercase alphanumeric string, or empty string if input is null/blank.
     * @DateWritten 11/12/2026
     */
    private static String wordCharacters(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }

        StringBuilder cleaned = new StringBuilder();
        // Keep only letters and digits to mirror TextSanitizer's vocabulary normalization
        for (int charIdx = 0; charIdx < text.length(); charIdx++) {
            char currentChar = text.charAt(charIdx);
            if (Character.isLetterOrDigit(currentChar)) {
                cleaned.append(Character.toLowerCase(currentChar));
            }
        }
        return cleaned.toString();
    }

    /**
     * Converts a sanitized prefix into a SQL LIKE pattern with wildcard characters escaped.
     *
     * @param prefix The sanitized prefix string.
     * @return Escaped SQL LIKE pattern ending with '%' for prefix matching.
     * @DateWritten 11/12/2026
     */
    private static String toLikePattern(String prefix) {
        StringBuilder pattern = new StringBuilder();
        // Escape SQL LIKE wildcards ('%', '_', '\') so literal user characters do not
        // act as unintended wildcards in the database query
        for (int charIdx = 0; charIdx < prefix.length(); charIdx++) {
            char currentChar = prefix.charAt(charIdx);
            if (currentChar == '\\' || currentChar == '%' || currentChar == '_') {
                pattern.append('\\');
            }
            pattern.append(currentChar);
        }
        pattern.append('%');
        return pattern.toString();
    }
}