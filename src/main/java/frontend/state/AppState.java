/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * AppState Class
 *
 * Central observable application state container (Observer pattern) shared
 * across all JavaFX UI tabs. Holds reactive collections for vocabulary words,
 * generated sentence history, imported corpus records, and bigram transition
 * counts so edits, corpus imports, and sentence generation synchronize across
 * EditorView, VocabularyView, and ReportsView. Also coordinates database
 * hydration, offline demo fallbacks, and probabilistic/temperature generation.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 20, 2026 with the assistance of an AI tool.
 * Prompt Used:
 *      "I already set up the AppState observable lists, view-model records, and
 *      transitions map for my UI. Add sample sentences, demo history logs with
 *      duplicates, ingestDemoText(), and a placeholder generateMockSentence() algorithm
 *      so I can test the tabs offline and connect the real backend stuff later."
 * Revised by Oudom Pach (OTP220001) on 10/25/2026 (stream ingestion helper).
 * Revised by Oudom Pach (OTP220001) on 11/03/2026 (MySQL connection handling,
 * database hydration, and self-ingestion).
 * Revised by Oudom Pach (OTP220001) on 11/08/2026 (PR #70 query record hydration).
 * Revised by Ayush Kafley (axk220167) on 11/12/2026 (TextSanitizer consistency).
 * Revised by Andrew Park (AXP220253) on 11/16/2026 (probabilistic and
 * temperature sentence generation integration).
 * Revised by Ayush Kafley (axk220167) on 11/18/2026 (split applyIngestedWords).
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package frontend.state;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;
import backend.Ingestion.TextSanitizer;
import backend.ProbabilisticGenerator;
import backend.TemperatureGenerator;
import frontend.UIFactory;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

import java.sql.SQLException;
import java.util.*;
import backend.Ingestion.Token;

public class AppState {
    /**
     * Immutable UI view-model storing a word string, total occurrence count,
     * sentence-start count, sentence-end count, and unique follower count.
     */
    public record WordItem(String text, int total, int starts, int ends, int follows) {}

    /**
     * Immutable UI view-model storing a generated sentence, creation timestamp,
     * and the algorithm used to generate it.
     */
    public record LogItem(String sentence, String time, String algorithm) {}

    /**
     * Immutable UI view-model storing an imported .txt filename, formatted word
     * count, and import timestamp.
     */
    public record CorpusItem(String file, String count, String time) {}

    /**
     * Immutable UI view-model storing a follower word, transition frequency, and
     * formatted transition probability percentage.
     */
    public record TransitionItem(String word, int count, String probability) {}

    // Observable collections allow JavaFX views to react automatically to additions,
    // edits, and deletions without manual full-table refreshes
    private final ObservableList<WordItem> words = FXCollections.observableArrayList();
    private final ObservableList<LogItem> history = FXCollections.observableArrayList();
    private final ObservableList<CorpusItem> corpora = FXCollections.observableArrayList();

    // Nested map tracking word transitions: outer key = current word,
    // inner map = (following word -> pair frequency count)
    private final Map<String, Map<String, Integer>> transitions = new HashMap<>();
    // Footer status message bound to the application status bar
    private final StringProperty statusText = new SimpleStringProperty("Corpus engine online · Demo data · No database connected");
    private final Random random = new Random();

    // Active DatabaseManager reference (null when running in offline / demo mode)
    private DatabaseManager databaseManager;

    // Backend generation algorithms shared across editor autocomplete and sentence generation
    private final ProbabilisticGenerator probGenerator = new ProbabilisticGenerator(null);
    private final TemperatureGenerator tempGenerator = new TemperatureGenerator(null);

    // Built-in sample corpus used to seed offline demo mode at startup
    public static final String[] SAMPLES = {
            "It is a truth universally acknowledged that a single man in possession of a good fortune must be in want of a wife.",
            "It is not what we say or think that defines us but what we do.",
            "It was a delightful visit and a very agreeable evening.",
            "It is a pleasure to meet a person of such good understanding.",
            "It was impossible not to admire the beauty of the morning."
    };

    /**
     * Constructs an AppState initialized with sample corpus sentences, demo
     * generation history logs, and a placeholder corpus entry for offline mode.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public AppState() {
        // Seed in-memory demo words and transitions when starting offline
        ingestDemoText(String.join(" ", SAMPLES));

        // Populate initial generation history with the sample sentences
        for (int i = 0; i < SAMPLES.length; i++) {
            history.add(new LogItem(SAMPLES[i], "Today, 10:" + (42 - i), "Weighted Probabilistic"));
        }
        // Add two intentional duplicates of the first sample sentence so Tab 3's duplicate detector has demo data
        history.add(new LogItem(SAMPLES[0], "Today, 10:48", "Weighted Probabilistic"));
        history.add(new LogItem(SAMPLES[0], "Today, 10:49", "Weighted Probabilistic"));
        // Add a sample imported file entry for Tab 3's corpus table
        corpora.add(new CorpusItem("sample_corpus.txt", "91", "Demo corpus"));
    }

    public ObservableList<WordItem> getWords() { return words; }
    public ObservableList<LogItem> getHistory() { return history; }
    public ObservableList<CorpusItem> getCorpora() { return corpora; }
    public Map<String, Map<String, Integer>> getTransitions() {return transitions;}

    /**
     * Retrieves outgoing transitions for currentWord using either temperature
     * scaling or baseline probabilistic weights.
     *
     * @param isTemp      True to apply temperature scaling; false for raw weights.
     * @param currentWord Seed word whose follower transitions are requested.
     * @return List of TransitionData candidates following currentWord.
     * @author Andrew Park (AXP220253)
     * @DateWritten 11/16/2026
     */
    public ArrayList<TransitionData> getTransitions(Boolean isTemp, String currentWord) {
        if(isTemp)
            return tempGenerator.getTransitions(new WordData(currentWord));
        else
            return probGenerator.getTransitions(new WordData(currentWord));
    }

    public void setTemperature(double temperature) {tempGenerator.setTemperature((float)temperature);}
    public StringProperty statusTextProperty() { return statusText; }

    /**
     * Updates the footer status bar message across the application.
     *
     * @param message Status message to display.
     */
    public void setStatus(String message) { statusText.set(message); }

    public DatabaseManager getDatabaseManager() { return databaseManager; }

    /**
     * Assigns the active DatabaseManager reference and propagates it to both
     * backend sentence generators so they share the same connection.
     *
     * @param databaseManager Active DatabaseManager instance, or null for offline mode.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    public void setDatabaseManager(DatabaseManager databaseManager) {
        this.databaseManager = databaseManager;
        this.probGenerator.setDatabaseManager(databaseManager);
        this.tempGenerator.setDatabaseManager(databaseManager);
    }

    public boolean isDatabaseConnected() { return databaseManager != null; }

    /**
     * Hydrates the in-memory AppState collections directly from MySQL tables
     * (words, transitions, imported_files) and binds the generators to db.
     *
     * @param db Connected DatabaseManager to query for existing corpus data.
     * @throws SQLException If any database read operation fails.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public void loadFromDatabase(DatabaseManager db) throws SQLException {
        this.databaseManager = db;
        this.probGenerator.setDatabaseManager(db);
        this.tempGenerator.setDatabaseManager(db);

        List<DatabaseManager.ImportedFileRecord> files = db.getImportedFileRecords();
        List<WordData> dbWords = db.getAllWordData();
        List<TransitionData> dbTransitions = db.getAllTransitions();

        // Keep initial state intact when the database has no imported corpora yet
        if (dbWords.isEmpty() && files.isEmpty()) {
            setStatus("MySQL connected · Database is empty. Import a .txt corpus to begin.");
            return;
        }

        // Clear mock demo data and history before loading real database records
        words.clear();
        transitions.clear();
        corpora.clear();
        history.clear();

        // Rebuild in-memory transition lookup map from persisted bigram rows
        for (TransitionData t : dbTransitions) {
            transitions.computeIfAbsent(t.getWord(), k -> new HashMap<>())
                    .put(t.getNextWord(), t.getFrequency());
        }

        // Convert database WordData rows into observable WordItem view-models
        List<WordItem> loadedWords = new ArrayList<>();
        for (WordData wd : dbWords) {
            int follows = transitions.getOrDefault(wd.getWord(), Map.of()).size();
            loadedWords.add(new WordItem(wd.getWord(), wd.getTotalFrequency(), wd.getStartFrequency(), wd.getEndFrequency(), follows));
        }
        words.setAll(loadedWords);

        // Populate imported file records for the Reports tab
        for (DatabaseManager.ImportedFileRecord f : files) {
            corpora.add(new CorpusItem(f.filename(), String.format("%,d words", f.wordCount()), f.importDate()));
        }

        setStatus(String.format("MySQL connected · Loaded %,d words and %,d bi-gram pairs", words.size(), dbTransitions.size()));
    }

    /**
     * Merges newly ingested corpus words and transitions into in-memory
     * collections and prepends an imported file entry to the corpora list.
     *
     * @param bookTitle      Display title of the ingested book or batch.
     * @param totalWords     Total token count contributed by the import.
     * @param sizeBytes      Source file size in bytes.
     * @param newWords       Aggregated WordData entries to merge.
     * @param newTransitions Aggregated TransitionData entries to merge.
     * @author Oudom Pach (OTP220001), Ayush Kafley (axk220167)
     * @DateWritten 10/20/2026 Revised: 11/18/2026
     */
    public void applyIngestedCorpus(String bookTitle, int totalWords, long sizeBytes,
                                    Collection<WordData> newWords, Collection<TransitionData> newTransitions) {
        // Delegate word/transition merging so self-ingestion can update counts without adding a file row
        applyIngestedWords(newWords, newTransitions);
        // Prepend newest import so it appears at the top of the Reports table
        corpora.add(0, new CorpusItem(bookTitle, String.format("%,d words", totalWords), UIFactory.now()));
    }

    /**
     * Merges incoming words and transitions into the in-memory observable state
     * without recording a new file entry (used by self-ingestion workflows).
     *
     * @param newWords       Aggregated WordData entries to add to existing counts.
     * @param newTransitions Aggregated TransitionData entries to merge into transitions.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/18/2026
     */
    public void applyIngestedWords(Collection<WordData> newWords, Collection<TransitionData> newTransitions){
        // Accumulate bigram transition counts into existing transition maps
        for (TransitionData t : newTransitions) {
            transitions.computeIfAbsent(t.getWord(), k -> new HashMap<>())
                    .merge(t.getNextWord(), t.getFrequency(), Integer::sum);
        }

        // Preserve alphabetical ordering via TreeMap while summing existing and incoming counts
        Map<String, int[]> countMap = new TreeMap<>();
        for (WordItem existing : words) {
            countMap.put(existing.text(), new int[]{existing.total(), existing.starts(), existing.ends()});
        }
        for (WordData wd : newWords) {
            int[] counts = countMap.computeIfAbsent(wd.getWord(), k -> new int[3]);
            counts[0] += wd.getTotalFrequency();
            counts[1] += wd.getStartFrequency();
            counts[2] += wd.getEndFrequency();
        }

        List<WordItem> updatedList = new ArrayList<>();
        countMap.forEach((w, c) -> {
            int follows = transitions.getOrDefault(w, Map.of()).size();
            updatedList.add(new WordItem(w, c[0], c[1], c[2], follows));
        });
        words.setAll(updatedList);
    }

    /**
     * Sanitizes and self-ingests a generated sentence into both MySQL (when
     * connected) and the in-memory observable collections.
     *
     * @param sentence Raw sentence text to ingest back into the corpus.
     * @author Oudom Pach (OTP220001), Ayush Kafley (axk220167)
     * @DateWritten 11/03/2026 Revised: 11/12/2026
     */
    public void selfIngestSentence(String sentence) {
        // Normalize with TextSanitizer so self-ingested keys match Gutenberg vocabulary keys
        String clean = TextSanitizer.sanitize(sentence);
        if (clean.isEmpty()) return;
        String[] tokens = clean.split("\\s+");
        if (tokens.length == 0) return;

        Map<String, WordData> wordBatch = new HashMap<>();
        List<TransitionData> transBatch = new ArrayList<>();

        for (int i = 0; i < tokens.length; i++) {
            String word = tokens[i];
            boolean isStart = (i == 0);
            boolean isEnd = (i == tokens.length - 1);

            WordData wd = wordBatch.get(word);
            if (wd == null) {
                wordBatch.put(word, new WordData(word, isStart, isEnd));
            } else {
                wd.addOccurrence(isStart, isEnd);
            }

            if (i + 1 < tokens.length) {
                transBatch.add(new TransitionData(tokens[i], tokens[i + 1]));
            }
        }

        // Persist to MySQL if a live database connection is active
        if (databaseManager != null) {
            try {
                databaseManager.batchAdd(wordBatch.values(), transBatch);
            } catch (SQLException e) {
                System.err.println("Self-ingest DB error: " + e.getMessage());
            }
        }

        // Synchronize in-memory UI state with the newly ingested sentence tokens
        applyIngestedCorpus("Self-Ingested", tokens.length, 0, wordBatch.values(), transBatch);
    }

    /**
     * Updates frequency counts for an existing word in MySQL when connected.
     *
     * @param word   Target word string to update.
     * @param total  Updated total frequency count.
     * @param starts Updated sentence-start count.
     * @param ends   Updated sentence-end count.
     * @throws SQLException If the database update fails.
     */
    public void updateWordInDb(String word, int total, int starts, int ends) throws SQLException {
        if (databaseManager != null) {
            databaseManager.updateWordFrequencies(word, total, starts, ends);
        }
    }

    /**
     * Deletes a word record from MySQL when a database connection is active.
     *
     * @param word Target word string to remove.
     * @throws SQLException If the database deletion fails.
     */
    public void deleteWordFromDb(String word) throws SQLException {
        if (databaseManager != null) {
            databaseManager.removeWord(word);
        }
    }

    /**
     * Counts how many times an exact sentence string appears in the generation
     * history for duplicate detection in ReportsView.
     *
     * @param sentence Sentence string to count.
     * @return Number of occurrences in the current session history.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public long countOccurrences(String sentence) {
        return history.stream().filter(l -> l.sentence().equals(sentence)).count();
    }

    /**
     * Parses raw text in memory into word counts and bigram transitions.
     * Retained as a safe offline demo fallback when no database is configured.
     *
     * @param text Raw multi-sentence text used to populate offline demo data.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public void ingestDemoText(String text) {
        // TreeMap keeps words sorted alphabetically while storing [0]=total, [1]=starts, [2]=ends
        Map<String, int[]> counts = new TreeMap<>();
        // Copy existing word counts so importing additional text accumulates rather than overwrites
        for (WordItem w : words) {
            counts.put(w.text(), new int[]{w.total(), w.starts(), w.ends()});
        }
        // Split raw text into sentences on terminal punctuation boundaries
        for (String sentence : text.split("[.!?]+")) {
            // Normalize case and strip punctuation while retaining letters, digits, apostrophes, and spaces
            String clean = sentence.toLowerCase().replaceAll("[^\\p{L}\\p{N}' ]", " ").trim();
            if (clean.isEmpty()) continue;
            String[] tokens = clean.split("\\s+");
            for (int i = 0; i < tokens.length; i++) {
                // Retrieve or initialize [total, starts, ends] count tuple for the current token
                int[] c = counts.computeIfAbsent(tokens[i], k -> new int[3]);
                // Increment total, start (index 0), and end (final index) frequency counters
                c[0]++;
                if (i == 0) c[1]++;
                if (i == tokens.length - 1) c[2]++;
                // Record adjacent word pair within the same sentence
                if (i + 1 < tokens.length) {
                    transitions.computeIfAbsent(tokens[i], k -> new HashMap<>()).merge(tokens[i + 1], 1, Integer::sum);
                }
            }
        }
        // Rebuild observable WordItem list from accumulated count tuples
        List<WordItem> updated = new ArrayList<>();
        counts.forEach((w, c) -> updated.add(new WordItem(w, c[0], c[1], c[2], transitions.getOrDefault(w, Map.of()).size())));
        words.setAll(updated);
    }

    /**
     * Generates a sentence starting from the seed word using either temperature
     * scaling or weighted probabilistic sampling via the database when connected,
     * falling back to generateMockSentence() in offline mode.
     *
     * @param first          Seed word to begin the generated sentence.
     * @param useTemperature True to use TemperatureGenerator; false for ProbabilisticGenerator.
     * @param temperature    Temperature scaling parameter applied when useTemperature is true.
     * @return Generated, capitalized, period-terminated sentence string.
     * @author Oudom Pach (OTP220001), Andrew Park (AXP220253)
     * @DateWritten 10/20/2026 Revised: 11/16/2026
     */
    public String generateSentence(String first, boolean useTemperature, float temperature) {
        if (databaseManager != null) {
            if (useTemperature) {
                tempGenerator.setTemperature(temperature);
                String s = tempGenerator.generateSentence(first, 24);
                if (s != null)
                    return s;
            } else {
                String s = probGenerator.generateSentence(first, 24);
                if (s != null)
                    return s;
            }
        }

        // Fallback to offline in-memory sentence generator when MySQL is disconnected or returns null
        return generateMockSentence(first, !useTemperature);
    }

    /**
     * Generates a sentence purely from in-memory transitions when running offline,
     * supporting both weighted probabilistic sampling and uniform random selection.
     *
     * @param first    Seed word to start the sentence (defaults to "it" if blank/null).
     * @param weighted True for frequency-weighted sampling; false for uniform random choice.
     * @return Generated sentence formatted with initial capitalization and trailing period.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public String generateMockSentence(String first, boolean weighted) {
        // Normalize seed word to first lowercase token, falling back to "it" when unavailable
        String current = (first == null || first.isBlank()) ? "it" : first.strip().toLowerCase().split("\\s+")[0];
        if (current.isBlank()) current = "it";
        List<String> result = new ArrayList<>();
        result.add(current);
        // Generate up to 24 additional words for the sentence
        for (int i = 0; i < 24; i++) {
            Map<String, Integer> next = transitions.get(current);
            // Stop early if the current word is a dead end with no outgoing transitions
            if (next == null || next.isEmpty()) break;
            List<String> keys = new ArrayList<>(next.keySet());
            if (weighted) {
                // Weighted Probabilistic: sample a point in total weight and subtract weights until < 0
                int pick = random.nextInt(next.values().stream().mapToInt(Integer::intValue).sum());
                for (String key : keys) {
                    pick -= next.get(key);
                    if (pick < 0) {
                        current = key;
                        break;
                    }
                }
            } else {
                // Uniform fallback: select any known follower with equal probability
                current = keys.get(random.nextInt(keys.size()));
            }
            result.add(current);
            // Look up WordItem metadata to detect whether current word can naturally end a sentence
            WordItem w = null;
            for (WordItem candidate : words) {
                if (candidate.text().equals(current)) {
                    w = candidate;
                    break;
                }
            }
            // Naturally terminate once length exceeds 6 words and a known sentence-ending word appears
            if (result.size() > 6 && w != null && w.ends() > 0) break;
        }
        // Capitalize the first word and terminate with a period
        String sentence = String.join(" ", result);
        return Character.toUpperCase(sentence.charAt(0)) + sentence.substring(1) + ".";
    }

    /**
     * Consumes a Token iterator stream to accumulate word counts and bigram
     * transitions directly into the in-memory observable state.
     *
     * @param tokenizer Iterator yielding sanitized corpus Token instances.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/25/2026
     */
    public void ingestCorpusStream(Iterator<Token> tokenizer) {
        Map<String, int[]> counts = new TreeMap<>();
        // Preserve existing counts from previous imports so multiple corpora accumulate
        for (WordItem w : words) {
            counts.put(w.text(), new int[]{w.total(), w.starts(), w.ends()});
        }

        String previousWord = null;
        int wordCount = 0;

        while (tokenizer.hasNext()) {
            Token token = tokenizer.next();
            String word = token.getWord().toLowerCase();
            if (word.isEmpty()) continue;

            wordCount++;
            int[] c = counts.computeIfAbsent(word, k -> new int[3]);
            // Increment total occurrence frequency
            c[0]++;

            if (token.isStart()) {
                // Increment sentence-start count and break previous transition chain at sentence boundary
                c[1]++;
                previousWord = null;
            }
            if (token.isEnd()) {
                // Increment sentence-end count
                c[2]++;
            }

            // Record bigram transition only within the same sentence
            if (previousWord != null) {
                transitions.computeIfAbsent(previousWord, k -> new HashMap<>())
                        .merge(word, 1, Integer::sum);
            }
            previousWord = word;
        }

        // Refresh observable words list so Tab 2 and Tab 3 reflect the streamed corpus
        List<WordItem> updated = new ArrayList<>();
        counts.forEach((w, c) -> updated.add(new WordItem(w, c[0], c[1], c[2], transitions.getOrDefault(w, Map.of()).size())));
        words.setAll(updated);
    }

    // Observable version counter allowing views (e.g., ReportsView) to auto-refresh on DB updates
    private final IntegerProperty dataVersion = new SimpleIntegerProperty(0);

    public IntegerProperty dataVersionProperty() {return dataVersion;}

    /**
     * Increments dataVersion to notify listening views that persisted data changed.
     */
    public void notifiDataChanged() {dataVersion.set(dataVersion.get() + 1);}
}
