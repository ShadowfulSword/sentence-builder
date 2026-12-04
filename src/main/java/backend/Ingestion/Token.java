/* *****************************************************************************
 * Token Class
 *
 * Represents a single sanitized word extracted from a sentence during corpus
 * ingestion. Tracks the word's text, its 0-based position within the sentence,
 * and boundary flags (isStart, isEnd) used to start and terminate Markov
 * chain transitions without bleeding across sentence boundaries.
 *
 * Written by Gabriel Goble (GGG220000) for CS4485.0W1, Sentence-Builder Project,
 * starting October 16, 2026.
 * Updated by Gabriel Goble (GGG220000) on 12/1/2026 to ensure proper documentation with
 *                                      the assistance of an AI tool (Google Gemini) Prompt Used: "Audit the
 *                                      Java source files in the Sentence-Builder repository against
 *                                      Prof. John Cole's High-Level Language Documentation Standards
 *                                      (rules 1–10). For each file, identify missing or inaccurate
 *                                      module/method headers, single-character loop/index variables,
 *                                      and inline comments that describe what the code does rather than
 *                                      why, and rewrite the files with complete module headers, Javadoc
 *                                      input/output descriptions, searchable loop variable names, and
 *                                      'why'-focused inline comments without altering functional behavior."
 ***************************************************************************** */

package backend.Ingestion;
public class Token {
    // Sanitized lowercase word text
    String word;
    // True if this word begins a sentence (eligible as a sentence starter)
    boolean isStart;
    // True if this word ends a sentence (terminates outgoing Markov transitions)
    boolean isEnd;
    // Zero-based word position within the current sentence
    int index;

    /**
     * Constructs a fully initialized Token with boundary flags and sentence offset.
     *
     * @param word    The sanitized word text.
     * @param isStart True if this token is the first word in its sentence.
     * @param isEnd   True if this token is the last word in its sentence.
     * @param index   The 0-based position of the word in the sentence.
     */
    public Token(String word, boolean isStart, boolean isEnd, int index) {
        this.word = word;
        this.isStart = isStart;
        this.isEnd = isEnd;
        this.index = index;
    }

    /**
     * Default no-argument constructor for incremental field population.
     */
    public Token() {}

    public String getWord() {
        return word;
    }
    public void setWord(String word) {
    this.word = word;
    }

    public boolean isStart() {
        return isStart;
    }
    public void setStart(boolean isStart) {
        this.isStart = isStart;
    }

    public boolean isEnd() {
        return isEnd;
    }
    public void setEnd(boolean isEnd) {
        this.isEnd = isEnd;
    }

    public int getIndex() {
        return index;
    }
    public void setIndex(int index) {
        this.index = index;
    }
}
