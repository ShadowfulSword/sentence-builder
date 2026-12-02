/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * TransitionData Class
 *
 * Represents a directed bigram transition between a preceding word and a
 * following nextWord along with its observed frequency count in the corpus.
 * Used during ingestion batching, database retrieval, and temperature scaling.
 *
 * Written by Ayush Kafley (axk220167) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 25, 2026.
 * Revised by Oudom Pach (OTP220001) on 11/03/2026 (added 3-argument constructor
 * with frequency count for database hydration).
 * Revised by Oudom Pach (OTP220001) on 11/08/2026 (preserved 3-argument
 * constructor and deduplicated during merge).
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend.Database;

public class TransitionData {
    // Preceding word in the bigram transition
    private final String word;
    // Following word in the bigram transition
    private final String nextWord;
    // Observed or temperature-scaled transition frequency (defaults to 1 on first sighting)
    private int frequency = 1;

    /**
     * Constructs a TransitionData entry with an initial frequency of 1.
     *
     * @param word     Preceding word in the bigram pair.
     * @param nextWord Following word in the bigram pair.
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/25/2026
     */
    public TransitionData(String word, String nextWord){
        this.word = word;
        this.nextWord = nextWord;
    }

    /**
     * Constructs a TransitionData entry with an explicit frequency count
     * (used when hydrating persisted transitions from MySQL).
     *
     * @param word      Preceding word in the bigram pair.
     * @param nextWord  Following word in the bigram pair.
     * @param frequency Initial transition frequency count.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026 Revised: 11/08/2026
     */
    public TransitionData(String word, String nextWord, int frequency){
        this.word = word;
        this.nextWord = nextWord;
        this.frequency = frequency;
    }

    /**
     * Increments this transition's frequency by 1.
     * Always increments because callers only invoke this method when an
     * additional occurrence is observed during ingestion.
     *
     * @author Ayush Kafley (axk220167)
     * @DateWritten 10/25/2026
     */
    public void addFrequency(){frequency++;}

    /**
     * Overwrites this transition's frequency weight (used by TemperatureGenerator
     * to apply temperature-scaled integer weights before sampling).
     *
     * @param frequency Updated frequency weight.
     */
    public void setFrequency(int frequency){this.frequency = frequency;}

    public String getWord(){return word;}
    public String getNextWord(){return nextWord;}
    public int getFrequency(){return frequency;}
}
