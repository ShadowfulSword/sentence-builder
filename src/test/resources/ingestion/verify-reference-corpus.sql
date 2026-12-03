-- Issue #36: compare the GUI import with manually calculated reference counts.
-- Yaseen Hafid yxh190036 11/20/2026 CS 4485 Project

USE sentence_builder_issue36;

SELECT DATABASE() AS verification_database;

-- Check table sizes and overall counts.
WITH expected AS (
    SELECT 'unique_words' AS metric, 4 AS expected_value
    UNION ALL SELECT 'total_words', 6
    UNION ALL SELECT 'sentence_starts', 2
    UNION ALL SELECT 'sentence_ends', 2
    UNION ALL SELECT 'unique_bigrams', 3
    UNION ALL SELECT 'bigram_occurrences', 4
    UNION ALL SELECT 'imported_files', 1
), actual AS (
    SELECT 'unique_words' AS metric, COUNT(*) AS actual_value
    FROM words

    UNION ALL
    SELECT 'total_words', COALESCE(SUM(total_frequency), 0)
    FROM words

    UNION ALL
    SELECT 'sentence_starts', COALESCE(SUM(start_frequency), 0)
    FROM words

    UNION ALL
    SELECT 'sentence_ends', COALESCE(SUM(end_frequency), 0)
    FROM words

    UNION ALL
    SELECT 'unique_bigrams', COUNT(*)
    FROM transitions

    UNION ALL
    SELECT 'bigram_occurrences', COALESCE(SUM(frequency), 0)
    FROM transitions

    UNION ALL
    SELECT 'imported_files', COUNT(*)
    FROM imported_files
)
SELECT e.metric,
       e.expected_value,
       a.actual_value,
       CASE WHEN a.actual_value = e.expected_value
            THEN 'PASS'
            ELSE 'FAIL'
       END AS status
FROM expected e
JOIN actual a ON a.metric = e.metric
ORDER BY e.metric;

-- Check each word's frequency and sentence-position counts.
WITH expected AS (
    SELECT 'the' AS word,
           2 AS total_frequency,
           2 AS start_frequency,
           0 AS end_frequency
    UNION ALL SELECT 'cat', 2, 0, 0
    UNION ALL SELECT 'sat', 1, 0, 1
    UNION ALL SELECT 'ran', 1, 0, 1
)
SELECT e.word,
       e.total_frequency AS expected_total,
       w.total_frequency AS actual_total,
       e.start_frequency AS expected_starts,
       w.start_frequency AS actual_starts,
       e.end_frequency AS expected_ends,
       w.end_frequency AS actual_ends,
       CASE WHEN w.total_frequency = e.total_frequency
                 AND w.start_frequency = e.start_frequency
                 AND w.end_frequency = e.end_frequency
            THEN 'PASS'
            ELSE 'FAIL'
       END AS status
FROM expected e
LEFT JOIN words w ON w.word = e.word
ORDER BY e.word;

-- Resolve transition IDs back to words and compare bigram counts.
-- sat -> the crosses a sentence boundary and must not be stored.
WITH expected AS (
    SELECT 'the' AS word, 'cat' AS next_word, 2 AS frequency
    UNION ALL SELECT 'cat', 'sat', 1
    UNION ALL SELECT 'cat', 'ran', 1
    UNION ALL SELECT 'sat', 'the', 0
), actual AS (
    SELECT w1.word,
           w2.word AS next_word,
           t.frequency
    FROM transitions t
    JOIN words w1 ON t.word_id = w1.id
    JOIN words w2 ON t.next_word_id = w2.id
)
SELECT e.word,
       e.next_word,
       e.frequency AS expected_frequency,
       COALESCE(t.frequency, 0) AS actual_frequency,
       CASE WHEN e.frequency = 0 AND t.word IS NULL THEN 'PASS'
            WHEN e.frequency > 0 AND t.frequency = e.frequency THEN 'PASS'
            ELSE 'FAIL'
       END AS status
FROM expected e
LEFT JOIN actual t
    ON t.word = e.word
    AND t.next_word = e.next_word
ORDER BY e.word, e.next_word;

-- The importer stores the Gutenberg title in the filename column.
SELECT 'Issue 36 Reference Corpus' AS expected_filename,
       f.filename AS actual_filename,
       6 AS expected_wordcount,
       f.wordcount AS actual_wordcount,
       f.file_id,
       f.import_date,
       CASE WHEN f.file_id > 0
                 AND f.wordcount = 6
                 AND f.import_date IS NOT NULL
                 AND f.import_date <= CURRENT_TIMESTAMP
            THEN 'PASS'
            ELSE 'FAIL'
       END AS status
FROM (
    SELECT 'Issue 36 Reference Corpus' AS filename
) e
LEFT JOIN imported_files f ON f.filename = e.filename;