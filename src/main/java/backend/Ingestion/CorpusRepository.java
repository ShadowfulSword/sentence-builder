/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * Corpus Repository Class
 *
 * Bridges CorpusTokenizer and DatabaseManager by aggregating word frequencies
 * and adjacent word-pair (Markov bigram) transition counts in memory before
 * batch-inserting them into MySQL. Superseded for full-file UI imports by
 * MainApp's background ingestion task, though retained for legacy testing and
 * in-memory sentence ingestion.
 *
 * Written by Gabriel Goble (GGG220000) for CS4485.0W1, Sentence-Builder Project,
 * starting October 20, 2026.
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

package backend.Ingestion;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;

import java.sql.SQLException;
import java.util.*;

import static backend.Database.DatabaseManager.DB_URL;

public class CorpusRepository {

    /**
     * Ingests an entire Project Gutenberg file at the given path: opens the file,
     * validates metadata, checks for duplicate imports in the database, tokenizes
     * the text into word/transition maps, and persists the batch to MySQL.
     *
     * @param db   Active DatabaseManager connection for duplicate checks and batch inserts.
     * @param path File system path to the Project Gutenberg .txt file.
     * @throws SQLException If a database query or batch insert fails.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public static void ingestFile(DatabaseManager db, String path) throws SQLException {
        GutenbergIngestor ing = new GutenbergIngestor();

        // Attempt to open the target file before parsing headers
        boolean success = ing.openFile(path);
        if (!success) {
            System.out.println("File not found");
            return;
        }

        // Validate and extract Gutenberg header fields; abort if malformed
        success = ing.extractMetadata();
        if (!success) {
            System.out.println("Metadata extraction failed");
            return;
        }

        DocumentMetadata metadata = ing.getMetadata();
        System.out.println(metadata.getTitle());
        System.out.println(metadata.getAuthor());
        System.out.println(metadata.getDate());
        System.out.println(metadata.getBookNumber());
        System.out.println(metadata.getSizeBytes());

        // Prevent duplicate ingestion so word and transition frequencies are not inflated
        if (db.hasImportedFile(metadata.getTitle())) {
            System.out.println("File " + metadata.getTitle() + " already imported to DB");
            return;
        }

        // Aggregate word occurrences and bigram transitions in memory before hitting the DB
        // to minimize JDBC round-trips
        Map<String, WordData> words = new HashMap<>();
        Map<String, TransitionData> transitions = new HashMap<>();
        int totalWord = getTokens(new CorpusTokenizer(ing), words, transitions);

        // Commit aggregated counts and record the file title in the imported-files log
        db.batchAdd(words.values(), transitions.values());
        db.addImportedFile(metadata.getTitle(), totalWord);
        System.out.println("total words: " + totalWord);
    }

    /**
     * Consumes a stream of Tokens, accumulating per-word counts and adjacent-word
     * Markov transition frequencies into the provided maps.
     *
     * @param tokenizer   Iterator yielding sanitized word Tokens with boundary flags.
     * @param words       Map accumulating WordData entries keyed by lowercase word string.
     * @param transitions Map accumulating TransitionData entries keyed by "prevWord\0nextWord".
     * @return Total number of non-empty tokens processed from the iterator.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public static int getTokens(Iterator<Token> tokenizer, Map<String, WordData> words, Map<String, TransitionData> transitions) {
        int totalWords = 0;
        Token prev = null;

        // Iterate through every token in the stream and aggregate counts in memory
        while (tokenizer.hasNext()) {
            Token token = tokenizer.next();
            String word = token.getWord();

            // Skip empty tokens so blank strings are never inserted into the vocabulary table
            if (word == null || word.isEmpty()) {
                continue;
            }
            totalWords++;

            // Insert a new WordData entry or increment start/end/total counts on an existing entry
            WordData existingWord = words.get(word);
            if (existingWord == null) {
                words.put(word, new WordData(word, token.isStart(), token.isEnd()));
            } else {
                existingWord.addOccurrence(token.isStart(), token.isEnd());
            }

            // Record a bigram transition only when prev and current belong to the same sentence
            // (if prev.isEnd() is true, a new Markov chain begins at the current token)
            if (prev != null && !prev.isEnd()) {
                // Separate words with NUL ('\0') because sanitized words cannot contain NUL,
                // guaranteeing unambiguous composite keys (e.g., "a\0bc" vs "ab\0c")
                String transitionKey = prev.getWord() + "\0" + word;
                TransitionData transition = transitions.get(transitionKey);
                if (transition == null) {
                    transitions.put(transitionKey, new TransitionData(prev.getWord(), word));
                } else {
                    transition.addFrequency();
                }
            }
            prev = token;
        }

        return totalWords;
    }

    /**
     * Immutable container returning aggregated word and transition statistics produced
     * by ingestSentences() so callers can synchronize in-memory UI state.
     */
    public record SentanceResult(int totalWords, Collection<WordData> words, Collection<TransitionData> transitions) {}

    /**
     * Sanitizes, tokenizes, and aggregates a list of in-memory sentences, optionally
     * persisting the resulting counts to the database when a DatabaseManager is provided.
     *
     * @param db        Optional DatabaseManager for persistence; if null, counts are only returned.
     * @param sentences List of raw sentence strings to ingest.
     * @return A SentanceResult containing total words and aggregated WordData/TransitionData.
     * @throws SQLException If the database batch insert fails.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public static SentanceResult ingestSentences(DatabaseManager db, List<String> sentences) throws SQLException {
        Map<String, WordData> words = new HashMap<>();
        Map<String, TransitionData> transitions = new HashMap<>();

        // Tokenize each sentence independently so sentence boundaries are preserved
        int totalWords = 0;
        for (String sentence : sentences) {
            totalWords += getTokens(new CorpusTokenizer(sentence), words, transitions);
        }

        // Persist to MySQL only when tokens were produced and a live DB connection was supplied
        if (totalWords > 0 && db != null) {
            db.batchAdd(words.values(), transitions.values());
        }
        return new SentanceResult(totalWords, words.values(), transitions.values());
    }

    /**
     * Standalone entry point for benchmarking and testing file ingestion directly against MySQL.
     *
     * @param args Command-line arguments (unused).
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public static void main(String[] args) {
        long dbStart = System.nanoTime();
        // Open a managed DB connection and benchmark ingestion of a sample Gutenberg text
        try (DatabaseManager db = new DatabaseManager(DB_URL, "root2", "password0")) {
            ingestFile(db, "documents\\project_gutenberg\\a-farewell-to-arms.txt");
        } catch (SQLException e) {
            System.out.println("Can't connect to DB error: " + e.getMessage());
        } finally {
            System.out.println("DB took " + (System.nanoTime() - dbStart) / 1_000_000 + "ms to exec");
        }
    }
}