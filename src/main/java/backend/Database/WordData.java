/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * WordData Class
 *
 * Represents vocabulary statistics for a single sanitized word, tracking its
 * total occurrence count, sentence-start frequency, and sentence-end frequency
 * for corpus ingestion, database persistence, and sentence generation.
 *
 * Written by Ayush Kafley (axk220167) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 25, 2026.
 * Revised by Oudom Pach (OTP220001) on 11/03/2026 (added 4-argument constructor
 * with full frequencies for database hydration).
 * Revised by Oudom Pach (OTP220001) on 11/08/2026 (preserved 4-argument
 * constructor and deduplicated during merge).
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend.Database;

public class WordData {
    // Sanitized lowercase vocabulary word
    private final String word;
    // Total number of times this word appeared in the corpus (defaults to 1 on creation)
    private int totalFrequency = 1;
    // Number of times this word began a sentence
    private int startFrequency;
    // Number of times this word ended a sentence
    private int endFrequency;

    /**
     * Constructs a WordData entry initialized with a single total occurrence.
     *
     * @param word Sanitized lowercase word text.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/25/2026
     */
    public WordData(String word){
        this.word = word;
    }

    /**
     * Constructs a WordData entry from a single token sighting, initializing
     * sentence-start and sentence-end counts based on boundary flags.
     *
     * @param word    Sanitized lowercase word text.
     * @param isStart True if this sighting occurred at the start of a sentence.
     * @param isEnd   True if this sighting occurred at the end of a sentence.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/25/2026
     */
    public WordData(String word, boolean isStart, boolean isEnd){
        this.word = word;
        if(isStart)
            startFrequency++;
        if(isEnd)
            endFrequency++;
    }

    /**
     * Constructs a WordData entry with explicit frequency totals (used when
     * hydrating persisted vocabulary rows from MySQL).
     *
     * @param word           Sanitized lowercase word text.
     * @param totalFrequency Total occurrence count.
     * @param startFrequency Sentence-start occurrence count.
     * @param endFrequency   Sentence-end occurrence count.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public WordData(String word, int totalFrequency, int startFrequency, int endFrequency){
        this.word = word;
        this.totalFrequency = totalFrequency;
        this.startFrequency = startFrequency;
        this.endFrequency = endFrequency;
    }

    /**
     * Records an additional occurrence of this word during ingestion, always
     * incrementing totalFrequency and conditionally incrementing start/end counts.
     *
     * @param isStart True if this occurrence began a sentence.
     * @param isEnd   True if this occurrence ended a sentence.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/25/2026
     */
    public void addOccurrence(boolean isStart, boolean isEnd){
        totalFrequency ++;
        if(isStart)
            startFrequency++;
        if(isEnd)
            endFrequency++;
    }

    public String getWord(){return word;}
    public int getTotalFrequency(){return totalFrequency;}
    public int getStartFrequency(){return startFrequency;}
    public int getEndFrequency(){return endFrequency;}

}
