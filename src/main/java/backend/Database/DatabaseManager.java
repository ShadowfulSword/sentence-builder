/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * DatabaseManager Class
 *
 * Handles all MySQL database transactions including word/transition upserts,
 * updates, removals, batch ingestion, and UI reporting queries. Implements
 * AutoCloseable so callers can manage connection lifecycles cleanly via
 * try-with-resources blocks.
 *
 * Written by Ayush Kafley (axk220167) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 16, 2026.
 * Revised by Oudom Pach (OTP220001) on 11/03/2026 (added default connection
 * constants, ImportedFileRecord, createDefault(), and retrieval methods).
 * Revised by Oudom Pach (OTP220001) on 11/08/2026 (reconciled DEFAULT_URL and
 * ingestion retrieval methods with PR #70).
 * Revised by Oudom Pach (OTP220001) on 11/17/2026 (added protected no-arg
 * constructor for unit testing).
 * Updated by Gabriel Goble (GGG220000) on 11/18/2026:
 * Had class rewritten to reflect a change in the schema, had Gemini handle the rewriting
 * Prompt: can you modify the sql to have the words table have an int as a primary index and the
 * transitions to use that primary key as the foreign key. Can you also then go and modify the
 * DatabaseManager class to ensure all the interfaces work/output the same things they did before
 * but with the new schema, no mistakes.
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend.Database;
import javax.print.DocFlavor;
import javax.xml.transform.Result;

import java.sql.*;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class DatabaseManager implements AutoCloseable {
    // Default JDBC connection string enabling batched statement rewriting for ingestion throughput
    public static final String DB_URL = "jdbc:mysql://localhost:3306/sentence_builder?rewriteBatchedStatements=true";

    // Default connection credentials and URL alias used by createDefault() when env vars are unset
    public static final String DEFAULT_URL = DB_URL;
    public static final String DEFAULT_USER = "root";
    public static final String DEFAULT_PASSWORD = "";

    /**
     * Immutable record representing a row from the imported_files table.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    public record ImportedFileRecord(int id, String filename, int wordCount, String importDate) {}

    /**
     * Factory method to establish a connection using environment
     * variables (SB_DB_URL, SB_DB_USER, SB_DB_PASSWORD) or defaults.
     *
     * @return DatabaseManager object connected to MySQL.
     * @throws SQLException If default connection fails to connect.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public static DatabaseManager createDefault() throws SQLException {
        String url = System.getenv("SB_DB_URL");
        if (url == null || url.isBlank()) url = DEFAULT_URL;
        String user = System.getenv("SB_DB_USER");
        if (user == null) user = DEFAULT_USER;
        String pword = System.getenv("SB_DB_PASSWORD");
        if (pword == null) pword = DEFAULT_PASSWORD;
        return new DatabaseManager(url, user, pword);
    }

    // Active JDBC connection shared across all queries on this instance
    private final Connection conn;

    // Maximum number of rows queued per JDBC batch before flushing to MySQL
    private static final int BATCH_SIZE = 5000;

    // Upsert statement inserting a new word or accumulating frequencies on key conflict
    private static final String WORD_UPSERT = "INSERT INTO words (word, total_frequency, start_frequency, end_frequency) "
            + "VALUES (?, ?, ?, ?) "
            + "ON DUPLICATE KEY UPDATE "
            + "total_frequency = words.total_frequency + VALUES(total_frequency), "
            + "start_frequency = words.start_frequency + VALUES(start_frequency), "
            + "end_frequency = words.end_frequency + VALUES(end_frequency)";

    // Upsert statement resolving word strings to integer PK IDs for transition storage
    private static final String TRANSITION_UPSERT = "INSERT INTO transitions (word_id, next_word_id, frequency) "
            + "VALUES ((SELECT id FROM words WHERE word = ?), (SELECT id FROM words WHERE word = ?), ?) "
            + "ON DUPLICATE KEY UPDATE "
            + "frequency = transitions.frequency + VALUES(frequency)";

    // Query fetching outgoing transitions for a given word sorted descending by frequency
    private static final String TRANSITION_GET = "SELECT w.word AS next_word, t.frequency "
        + "FROM transitions t "
        + "JOIN words w ON t.next_word_id = w.id "
        + "WHERE t.word_id = (SELECT id FROM words WHERE word = ?) "
        + "ORDER BY t.frequency DESC";

    // ESCAPE '\\' ensures literal '%' or '_' characters in user prefixes are not treated as wildcards
    private static final String WORD_PREFIX_GET = "SELECT word, total_frequency, start_frequency, end_frequency "
        + "FROM words WHERE word LIKE ? ESCAPE '\\\\' "
        + "ORDER BY total_frequency DESC LIMIT ?";

    /**
     * Opens a JDBC connection to MySQL using the supplied connection parameters.
     *
     * @param url   JDBC URL of the target database.
     * @param user  Database username.
     * @param pword Database password.
     * @throws SQLException If the connection attempt fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/16/2026
     */
    public DatabaseManager(String url, String user, String pword) throws SQLException {
        this.conn = DriverManager.getConnection(url, user, pword);
        System.out.println("Successfully opened connection to DB");
    }

    /**
     * Protected no-argument constructor initializing a null connection to enable
     * in-memory test doubles and offline unit testing without a live database.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/17/2026
     */
    protected DatabaseManager() {
        this.conn = null;
    }

    /**
     * AutoCloseable's close function overridden to release the JDBC connection cleanly.
     *
     * @throws SQLException If connection fails to close.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/20/2026
     */
    @Override
    public void close() throws SQLException {
        if(conn != null && !conn.isClosed())
            conn.close();
        System.out.println("Successfully closed connection to DB");
    }

    /**
     * Helper function to bind parameters to a PreparedStatement and execute an update.
     *
     * @param query  The parameterized SQL DML statement to execute.
     * @param params Ordered parameter values bound to placeholders in query.
     * @return The number of rows affected by the update.
     * @throws SQLException If an error occurs during statement preparation or execution.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/20/2026
     */
    private int execute(String query, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            for (int peramId = 0; peramId < params.length; peramId++)
                ps.setObject(peramId + 1, params[peramId]);
            return ps.executeUpdate();
        }
    }

    /**
     * Inserts a single word occurrence or increments its frequency counts by 1
     * if the word already exists in the words table.
     *
     * @param word    Word to be inserted or updated.
     * @param isStart True if word occurred at beginning of sentence.
     * @param isEnd   True if word occurred at end of sentence.
     * @throws SQLException If insert or update fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/23/2026
     */
    public void addWord(String word, boolean isStart, boolean isEnd) throws SQLException {
        execute(WORD_UPSERT, word, 1, isStart ? 1 : 0, isEnd ? 1 : 0);
    }

    /**
     * Inserts a bigram transition or increments its existing frequency by 1.
     *
     * @param word     The base word.
     * @param nextWord The word following the base word.
     * @throws SQLException If insert or update fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/23/2026
     */
    public void addTransition(String word, String nextWord) throws SQLException {
        execute(TRANSITION_UPSERT, word, nextWord, 1);
    }

    /**
     * Adds a new file record to imported_files after verifying it has not
     * already been imported.
     *
     * @param filename  The name/title of the imported file.
     * @param wordCount The number of words in the file.
     * @return True on a successful insert; false if the file already exists.
     * @throws SQLException If the duplicate check or insert fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/20/2026
     */
    public boolean addImportedFile(String filename, int wordCount) throws SQLException {
        // Guard against duplicate imports inflating corpus statistics
        if (hasImportedFile(filename))
            return false;

        String sql = "INSERT INTO imported_files (filename, wordcount) VALUES (?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, filename);
            ps.setInt(2, wordCount);
            ps.executeUpdate();
        }
        return true;
    }

    /**
     * Renames an existing word in the words table, rejecting collisions with
     * another existing vocabulary word to preserve uniqueness.
     *
     * @param oldWord Existing word text to replace.
     * @param newWord Target word text.
     * @return True if a row was updated; false if oldWord was not found.
     * @throws SQLException If newWord already exists or the update fails.
     */
    public boolean updateWordText(String oldWord, String newWord) throws SQLException {
        // Prevent renaming onto an already-present distinct word due to UNIQUE constraint
        if (!oldWord.equals(newWord) && hasWord(newWord))
            throw new SQLException("Cannot rename word " + oldWord + ": \"" + newWord + "\" already exists");
        return (execute("UPDATE words SET word = ? WHERE word = ?", newWord, oldWord)) > 0;
    }

    /**
     * Updates the frequency counts of a specific word in the words table.
     *
     * @param word           Target word to update.
     * @param totalFrequency Updated total occurrence count.
     * @param startFrequency Updated sentence-start occurrence count.
     * @param endFrequency   Updated sentence-end occurrence count.
     * @return True if the word existed and was updated; false otherwise.
     * @throws SQLException If the SQL update fails.
     */
    public boolean updateWordFrequencies(String word, int totalFrequency, int startFrequency, int endFrequency) throws SQLException {
        String sql_query = "UPDATE words SET total_frequency = ?, start_frequency = ?, end_frequency = ? "
                + "WHERE word = ?";
        return (execute(sql_query, totalFrequency, startFrequency, endFrequency, word)) > 0;
    }

    /**
     * Updates the frequency count of a specific (word, nextWord) bigram transition.
     *
     * @param word      Preceding word in the transition.
     * @param nextWord  Following word in the transition.
     * @param frequency Updated frequency weight.
     * @return True if the transition existed and was updated; false otherwise.
     * @throws SQLException If the SQL update fails.
     */
    public boolean updateTransitionFrequency(String word, String nextWord, int frequency) throws SQLException {
        String sql = "UPDATE transitions SET frequency = ? "
                + "WHERE word_id = (SELECT id FROM words WHERE word = ?) "
                + "AND next_word_id = (SELECT id FROM words WHERE word = ?)";
        return (execute(sql, frequency, word, nextWord)) > 0;
    }

    /**
     * Checks whether an imported file record with the given filename exists.
     *
     * @param filename Book title or filename to check.
     * @return True if already recorded in imported_files; false otherwise.
     * @throws SQLException If the query fails.
     */
    public boolean hasImportedFile(String filename) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM imported_files WHERE filename = ?")) {
            ps.setString(1, filename);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Checks whether a given word exists in the words table.
     *
     * @param word Vocabulary word to look up.
     * @return True if present; false otherwise.
     * @throws SQLException If the query fails.
     */
    public boolean hasWord(String word) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT 1 FROM words WHERE word = ?")) {
            ps.setString(1, word);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    /**
     * Deletes a specific (word, nextWord) transition row from transitions.
     *
     * @param word     Preceding word in the transition.
     * @param nextWord Following word in the transition.
     * @return True if a transition row was deleted; false otherwise.
     * @throws SQLException If the SQL delete fails.
     */
    public boolean removeTransition(String word, String nextWord) throws SQLException {
        String sql = "DELETE FROM transitions "
                + "WHERE word_id = (SELECT id FROM words WHERE word = ?) "
                + "AND next_word_id = (SELECT id FROM words WHERE word = ?)";
        return (execute(sql, word, nextWord)) > 0;
    }

    /**
     * Deletes an imported file entry from imported_files by its primary key ID.
     *
     * @param fileID Primary key identifier of the file record to remove.
     * @return True if a row was deleted; false otherwise.
     * @throws SQLException If the SQL delete fails.
     */
    public boolean removeImportedFile(int fileID) throws SQLException {
        return (execute("DELETE FROM imported_files WHERE file_id = ?", fileID)) > 0;
    }

    /**
     * Functional interface wrapping a unit of SQL work to execute atomically
     * inside inTransaction().
     */
    private interface SqlAction {
        void run() throws SQLException;
    }

    /**
     * Executes action inside a manual JDBC transaction, committing on success
     * and rolling back all partial writes if any SQL or runtime error occurs.
     *
     * @param action Callback containing one or more SQL operations to run atomically.
     * @throws SQLException If transaction management or the enclosed action fails.
     */
    private void inTransaction(SqlAction action) throws SQLException {
        // Disable autocommit so partial batch failures roll back cleanly instead of leaving corrupt state
        boolean oldAutoCommit = conn.getAutoCommit();
        conn.setAutoCommit(false);

        try {
            action.run();
            conn.commit();
        } catch (SQLException | RuntimeException e) {
            // Roll back all statements executed within this transaction on failure
            conn.rollback();
            throw e;
        } finally {
            // Restore original autocommit mode so subsequent callers are unaffected
            conn.setAutoCommit(oldAutoCommit);
        }
    }

    /**
     * Retrieves all outgoing bigram transitions starting from from_word, ordered
     * descending by frequency.
     *
     * @param from_word Preceding word whose followers are queried.
     * @return List of TransitionData entries, or null if a SQL error occurs.
     */
    public ArrayList<TransitionData> getTransitions(String from_word) {
        try (PreparedStatement pstmt = conn.prepareStatement(TRANSITION_GET)) {
            pstmt.setString(1, from_word);
            try (ResultSet rs = pstmt.executeQuery()) {
                ArrayList<TransitionData> result = new ArrayList<>();
                while (rs.next())
                    result.add(new TransitionData(from_word, rs.getString("next_word"), rs.getInt("frequency")));
                return result;
            }
        } catch (SQLException e) {
            return null;
        }
    }

    /**
     * Retrieves frequency metadata for a single word from the words table.
     *
     * @param word Vocabulary word to look up.
     * @return Populated WordData instance, or null if absent or on SQL error.
     */
    public WordData getWordData(String word) {
        try (PreparedStatement pstmt = conn.prepareStatement(
                "SELECT total_frequency, start_frequency, end_frequency FROM words WHERE word = ?")) {
            pstmt.setString(1, word);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (!rs.next())
                    return null;
                return new WordData(word, rs.getInt("total_frequency"), rs.getInt("start_frequency"), rs.getInt("end_frequency"));
            }
        } catch (SQLException e) {
            e.printStackTrace();
            return null;
        }
    }

    /**
     * Queries words matching the escaped SQL LIKE prefix pattern, ordered from
     * highest to lowest global corpus frequency.
     *
     * @param likePrefix Escaped LIKE pattern already ending with a '%' wildcard.
     * @param limit      Maximum number of matching rows to return.
     * @return List of matching WordData entries ordered by total_frequency descending.
     * @throws SQLException If the prefix query fails.
     */
    public List<WordData> findWordsByPrefix(String likePrefix, int limit) throws SQLException
    {
        List<WordData> matches = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(WORD_PREFIX_GET)) {
            ps.setString(1, likePrefix);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    matches.add(new WordData(
                            rs.getString("word"),
                            rs.getInt("total_frequency"),
                            rs.getInt("start_frequency"),
                            rs.getInt("end_frequency")));
                }
            }
        }
        return matches;
    }

    /**
     * Atomically removes a word from the words table along with all incoming
     * and outgoing transitions referencing its primary key ID.
     *
     * @param word Vocabulary word to delete.
     * @return True if the word existed and was deleted; false otherwise.
     * @throws SQLException If the deletion transaction fails.
     */
    public boolean removeWord(String word) throws SQLException {
        boolean[] removed = new boolean[1];
        inTransaction(() -> {
            Integer wordId = null;
            try (PreparedStatement ps = conn.prepareStatement("SELECT id FROM words WHERE word = ?")) {
                ps.setString(1, word);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        wordId = rs.getInt("id");
                    }
                }
            }

            // Delete dependent transition rows before deleting the parent word row to satisfy FK constraints
            if (wordId != null) {
                execute("DELETE FROM transitions WHERE word_id = ? OR next_word_id = ?", wordId, wordId);
                removed[0] = (execute("DELETE FROM words WHERE id = ?", wordId)) > 0;
            }
        });
        return removed[0];
    }

    /**
     * Atomically batch-upserts collections of words and transitions within a
     * single database transaction.
     *
     * @param words       Vocabulary entries to insert or accumulate.
     * @param transitions Bigram transitions to insert or accumulate.
     * @throws SQLException If either batch upsert fails (triggering rollback).
     */
    public void batchAdd(Collection<WordData> words, Collection<TransitionData> transitions) throws SQLException {
        inTransaction(() -> {
            // Upsert words first so foreign-key lookups in transitions resolve all word IDs
            batchUpsertWords(words);
            batchUpsertTransition(transitions);
        });
    }

    /**
     * Batch-upserts WordData entries in chunks of BATCH_SIZE to avoid exceeding
     * JDBC packet/memory limits on large corpora.
     *
     * @param words Collection of WordData records to upsert.
     * @throws SQLException If batch execution fails.
     */
    private void batchUpsertWords(Collection<WordData> words) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(WORD_UPSERT)) {
            int n = 0;
            for (WordData w : words) {
                ps.setString(1, w.getWord());
                ps.setLong(2, w.getTotalFrequency());
                ps.setLong(3, w.getStartFrequency());
                ps.setLong(4, w.getEndFrequency());

                ps.addBatch();
                if (++n % BATCH_SIZE == 0)
                    ps.executeBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Batch-upserts TransitionData entries in chunks of BATCH_SIZE.
     *
     * @param transitions Collection of TransitionData records to upsert.
     * @throws SQLException If batch execution fails.
     */
    private void batchUpsertTransition(Collection<TransitionData> transitions) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(TRANSITION_UPSERT)) {
            int n = 0;
            for (TransitionData t : transitions) {
                ps.setString(1, t.getWord());
                ps.setString(2, t.getNextWord());
                ps.setInt(3, t.getFrequency());

                ps.addBatch();
                if (++n % BATCH_SIZE == 0)
                    ps.executeBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * Retrieves all vocabulary rows from the words table ordered descending by
     * total frequency.
     *
     * @return List of all stored WordData entries.
     * @throws SQLException If the query fails.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public List<WordData> getAllWordData() throws SQLException {
        List<WordData> words = new ArrayList<>();
        String sql = "SELECT word, total_frequency, start_frequency, end_frequency FROM words ORDER BY total_frequency DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                words.add(new WordData(
                        rs.getString("word"),
                        rs.getInt("total_frequency"),
                        rs.getInt("start_frequency"),
                        rs.getInt("end_frequency")
                ));
            }
        }
        return words;
    }

    /**
     * Retrieves all bigram transition rows from the transitions table by joining
     * word IDs back to their vocabulary text.
     *
     * @return List of all stored TransitionData entries.
     * @throws SQLException If the query fails.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    public List<TransitionData> getAllTransitions() throws SQLException {
        List<TransitionData> transitions = new ArrayList<>();
        String sql = "SELECT w1.word AS word, w2.word AS next_word, t.frequency "
                + "FROM transitions t "
                + "JOIN words w1 ON w1.id = t.word_id "
                + "JOIN words w2 ON w2.id = t.next_word_id";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                transitions.add(new TransitionData(
                        rs.getString("word"),
                        rs.getString("next_word"),
                        rs.getInt("frequency")
                ));
            }
        }
        return transitions;
    }

    /**
     * Retrieves all outgoing transitions for a specific word ordered descending
     * by transition frequency.
     *
     * @param word Source word whose outgoing transitions are queried.
     * @return List of TransitionData entries originating from word.
     * @throws SQLException If the query fails.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    public List<TransitionData> getTransitionsForWord(String word) throws SQLException {
        List<TransitionData> transitions = new ArrayList<>();
        String sql = "SELECT w1.word AS word, w2.word AS next_word, t.frequency "
                + "FROM transitions t "
                + "JOIN words w1 ON w1.id = t.word_id "
                + "JOIN words w2 ON w2.id = t.next_word_id "
                + "WHERE w1.word = ? "
                + "ORDER BY t.frequency DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, word);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    transitions.add(new TransitionData(
                            rs.getString("word"),
                            rs.getString("next_word"),
                            rs.getInt("frequency")
                    ));
                }
            }
        }
        return transitions;
    }

    /**
     * Retrieves all imported file history records ordered newest-first.
     *
     * @return List of ImportedFileRecord entries from imported_files.
     * @throws SQLException If the query fails.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public List<ImportedFileRecord> getImportedFileRecords() throws SQLException {
        List<ImportedFileRecord> files = new ArrayList<>();
        String sql = "SELECT file_id, filename, wordcount, import_date FROM imported_files ORDER BY import_date DESC";
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Timestamp ts = rs.getTimestamp("import_date");
                String dateStr = ts != null ? ts.toString() : "";
                files.add(new ImportedFileRecord(
                        rs.getInt("file_id"),
                        rs.getString("filename"),
                        rs.getInt("wordcount"),
                        dateStr
                ));
            }
        }
        return files;
    }

    /**
     * Retrieves every word with its frequency counts and unique follower count,
     * sorted alphabetically for VocabularyView.
     *
     * @return List of WordRow projections sorted by word.
     * @throws SQLException If the query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/05/2026
     */
    public List<WordRow> getAllWords() throws SQLException {
        List<WordRow> rows = new ArrayList<>();
        // Left join retains sentence-terminal words that have 0 outgoing transitions
        String query = """
                SELECT w.word, w.total_frequency, w.start_frequency, w.end_frequency, COUNT(t.next_word_id)
                FROM words w LEFT JOIN transitions t ON t.word_id = w.id
                GROUP BY w.id, w.word, w.total_frequency, w.start_frequency, w.end_frequency
                ORDER BY w.word""";

        try (Statement s = conn.createStatement()) {
            try (ResultSet rs = s.executeQuery(query)) {
                while (rs.next()) {
                    rows.add(new WordRow(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getInt(4), rs.getInt(5)));
                }
            }
        }
        return rows;
    }

    /**
     * Retrieves every word following the passed word, ordered by highest
     * frequency first and alphabetically on ties.
     *
     * @param word Target word whose followers are requested.
     * @return List of FollowerRow entries (empty if the word only ends sentences).
     * @throws SQLException If the query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/05/2026
     */
    public List<FollowerRow> getFollowers(String word) throws SQLException {
        List<FollowerRow> rows = new ArrayList<>();
        String query = "SELECT w.word, t.frequency "
                + "FROM transitions t "
                + "JOIN words w ON t.next_word_id = w.id "
                + "WHERE t.word_id = (SELECT id FROM words WHERE word = ?) "
                + "ORDER BY t.frequency DESC, w.word ASC";
        try (PreparedStatement ps = conn.prepareStatement(query)) {
            ps.setString(1, word);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next())
                    rows.add(new FollowerRow(rs.getString(1), rs.getInt(2)));
            }
        }
        return rows;
    }

    /**
     * Queries aggregate corpus health metrics: unique word count, total bigram
     * transition count, and the most frequent sentence-starting word.
     *
     * @return CorpusStats summary record.
     * @throws SQLException If the aggregate query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/05/2026
     */
    public CorpusStats getCorpusStats() throws SQLException {
        String query = """
                SELECT (SELECT COUNT(*) FROM words),
                       (SELECT COUNT(*) FROM transitions),
                       (SELECT word FROM words WHERE start_frequency > 0 ORDER BY start_frequency DESC, word ASC LIMIT 1)""";
        try (Statement s = conn.createStatement()) {
            try (ResultSet rs = s.executeQuery(query)) {
                // Aggregate subquery always returns exactly one summary row
                rs.next();
                return new CorpusStats(rs.getInt(1), rs.getInt(2), rs.getString(3));
            }
        }
    }

    /**
     * Retrieves all imported file records ordered by newest import timestamp
     * for display in ReportsView.
     *
     * @return List of ImportedFileRow projections.
     * @throws SQLException If the query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/05/2026
     */
    public List<ImportedFileRow> getImportedFiles() throws SQLException {
        List<ImportedFileRow> rows = new ArrayList<>();
        String query = "SELECT filename, wordcount, import_date FROM imported_files ORDER BY import_date DESC";

        try (Statement s = conn.createStatement()) {
            try (ResultSet rs = s.executeQuery(query)) {
                while (rs.next())
                    rows.add(new ImportedFileRow(rs.getString(1), rs.getInt(2), rs.getTimestamp(3).toLocalDateTime()));
            }
        }
        return rows;
    }

    /**
     * Selects a uniformly random word that has starting frequency > 0
     * from the words table using an offset query.
     *
     * @return Randomly chosen word string, or null if the words table is empty.
     * @throws SQLException If the query fails.
     * @author Gabriel Goble (ggg220167)
     * @DateWritten 12/02/2026
     */
    public String getRandomStartingWord() throws SQLException {
        int totalRow = 0;
        try (Statement s = conn.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM words WHERE start_frequency > 0");
            rs.next();
            totalRow = rs.getInt(1);
        }
        if (totalRow == 0)
            return null;

        int rand = (int) (Math.random() * totalRow);
        try (PreparedStatement ps = conn.prepareStatement("SELECT word FROM words WHERE start_frequency > 0 ORDER BY word LIMIT 1 OFFSET ?")) {
            ps.setInt(1, rand);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * Selects a uniformly random word from the words table using an offset query.
     *
     * @return Randomly chosen word string, or null if the words table is empty.
     * @throws SQLException If the query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/05/2026
     */
    public String getRandomWord() throws SQLException {
        int totalRow = 0;
        try (Statement s = conn.createStatement()) {
            ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM words");
            rs.next();
            totalRow = rs.getInt(1);
        }
        if (totalRow == 0)
            return null;

        int rand = (int) (Math.random() * totalRow);
        try (PreparedStatement ps = conn.prepareStatement("SELECT word FROM words ORDER BY word LIMIT 1 OFFSET ?")) {
            ps.setInt(1, rand);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * Batch-inserts generated sentences and their algorithm/self-ingest flags
     * into generated_sentences atomically.
     *
     * @param sentences      Generated sentence strings to log.
     * @param algorithm      Name of the generation algorithm used.
     * @param isSelfIngested True if the batch was also ingested into the corpus.
     * @throws SQLException If the batch insert transaction fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/18/2026
     */
    public void addGeneratedSentences(Collection<String> sentences, String algorithm, boolean isSelfIngested) throws SQLException{
        String sql = "INSERT INTO generated_sentences (sentence, algorithm, self_ingested) VALUES (?, ? , ?)";
        inTransaction(() ->{
            try(PreparedStatement ps = conn.prepareStatement(sql)){
                int n = 0;
                for(String s : sentences){
                    ps.setString(1, s);
                    ps.setString(2, algorithm);
                    ps.setBoolean(3, isSelfIngested);
                    ps.addBatch();
                    if(++n % BATCH_SIZE == 0)
                        ps.executeBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /**
     * Retrieves all persisted generated sentence records sorted newest-first
     * for display in ReportsView.
     *
     * @return List of GeneratedScentenceRow projections.
     * @throws SQLException If the query fails.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/19/2026
     */
    public List<GeneratedScentenceRow> getGeneratedSentences() throws SQLException{
        List<GeneratedScentenceRow> rows = new ArrayList<>();
        String query = "SELECT sentence, algorithm, generated_at FROM generated_sentences ORDER BY generated_at DESC, sentence_id DESC";
        try (Statement s = conn.createStatement()) {
            try (ResultSet rs = s.executeQuery(query)) {
                while (rs.next())
                    rows.add(new GeneratedScentenceRow(rs.getString(1), rs.getString(2), rs.getTimestamp(3).toLocalDateTime()));
            }
        }
        return  rows;
    }
}
