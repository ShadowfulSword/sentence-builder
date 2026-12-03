/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * Corpus Tokenizer Class
 *
 * Implements Java's Iterator<Token> interface to stream sanitized words one by
 * one from either a multi-sentence GutenbergIngestor file stream or a single
 * in-memory sentence string (used when self-ingesting generated sentences).
 * Attaches sentence-boundary flags (isStart, isEnd) and word positions to each
 * Token so downstream database ingestion preserves sentence boundaries.
 *
 * Written by Gabriel Goble (GGG220000) for CS4485.0W1, Sentence-Builder Project,
 * starting October 30, 2026.
 * Edited by Yaseen Hafid (yxh190038) on 11/06/2026 (issue #18).
 * Edited by Ayush Kafley (axk220167) on 11/17/2026 (single-sentence ingestion).
 * Documentation updated by Gabriel Goble (GGG220000) on December 1, 2026 with
 * the assistance of an AI tool (Google Gemini). Prompt Used: "Audit the
 *                            Java source files in the Sentence-Builder repository against
 *                            Prof. John Cole's High-Level Language Documentation Standards
 *                            (rules 1–10). For each file, identify missing or inaccurate
 *                            module/method headers, single-character loop/index variables,
 *                            and inline comments that describe what the code does rather than
 *                            why, and rewrite the files with complete module headers, Javadoc
 *                            input/output descriptions, searchable loop variable names, and
 *                            'why'-focused inline comments without altering functional behavior."
 ***************************************************************************** */

package backend.Ingestion;

import java.util.Iterator;
import java.util.NoSuchElementException;

public class CorpusTokenizer implements Iterator<Token> {
    private GutenbergIngestor corpus; // Backing file stream; null in single-sentence mode
    private String sentence;          // Current sanitized, space-delimited sentence buffer
    private int charIndex;            // Current character offset within the active sentence
    private int wordPosition;         // Zero-based word counter within the active sentence

    /**
     * Constructs a streaming tokenizer backed by a Project Gutenberg file ingestor.
     * Preloads the first sanitized sentence so hasNext() can evaluate immediately.
     *
     * @param ingestor An opened GutenbergIngestor supplying sanitized sentences.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/30/2026
     */
    public CorpusTokenizer(GutenbergIngestor ingestor) {
        this.corpus = ingestor;
        this.sentence = corpus.getSanitizedSentence();
        this.charIndex = 0;
        this.wordPosition = 0;
    }

    /**
     * Constructs a single-sentence tokenizer for in-memory text (such as self-ingesting
     * generated sentences back into the database without reading from a file).
     *
     * @param sentence Raw sentence text to sanitize and tokenize.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 11/17/2026
     */
    public CorpusTokenizer(String sentence) {
        this.corpus = null;
        this.sentence = TextSanitizer.sanitize(sentence);
        this.charIndex = 0;
        this.wordPosition = 0;
    }

    /**
     * Checks whether another word token is available in the current sentence or,
     * when streaming from a file, advances to the next available sentence.
     *
     * @return True if at least one more Token can be read; false at end of input.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    @Override
    public boolean hasNext() {
        // An empty or exhausted source has no remaining sentence buffer to read
        if (sentence == null) {
            return false;
        }

        // Current sentence is exhausted; either stop (single-sentence mode) or
        // pull the next sanitized sentence from the file stream and reset offsets
        if (sentence.length() <= charIndex) {
            if (corpus == null) {
                return false;
            }
            sentence = corpus.getSanitizedSentence();
            charIndex = 0;
            wordPosition = 0;
            return sentence != null;
        }
        return true;
    }

    /**
     * Extracts the next space-delimited word from the active sentence and wraps
     * it in a Token with sentence-start and sentence-end boundary metadata.
     *
     * @return The next Token in the stream.
     * @throws NoSuchElementException If no tokens remain in the corpus or sentence.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    @Override
    public Token next() {
        // Enforce standard Java Iterator contract when callers read past the end
        if (!hasNext()) {
            throw new NoSuchElementException("No more tokens in the corpus");
        }

        // TextSanitizer guarantees single-space separation, so the next space marks
        // the end of the current word (or end-of-string for the final word)
        int endOfWord = sentence.indexOf(" ", charIndex);
        if (endOfWord == -1) {
            endOfWord = sentence.length();
        }

        // Flag wordPosition == 0 as a sentence starter and endOfWord == length as a
        // sentence terminator so Markov transition chains do not cross sentence bounds
        Token token = new Token(
                sentence.substring(charIndex, endOfWord),
                wordPosition == 0,
                endOfWord == sentence.length(),
                wordPosition
        );

        // Advance past the trailing space delimiter for the next next() call
        charIndex = endOfWord + 1;
        wordPosition++;
        return token;
    }
}