/* CS 4485.0W1 - Senior Design Project
 * TransitionData Class
 *
 * This class is the definition for the info a word, nextWord pair or a transition needs. Each Transition object
 * will keep track of the current and next word and how frequency it happens.
 *
 * Written by Ayush Kafley (axk220167) for CS4488.0W1, Sentance-Builder Project,
 * October 25, 2026
 */

package backend.Database;

public class TransitionData {
    private final String word;
    private final String nextWord;
    private int frequency = 1;

    public TransitionData(String word, String nextWord){
        this.word = word;
        this.nextWord = nextWord;
    }
    // Oudom Pach OTP220001 11/3/2026 Revised: Added 3-argument constructor with frequency count for database hydration
    // Oudom Pach OTP220001 11/08/26 Revised: Preserved 3-argument constructor and deduplicated during merge
    public TransitionData(String word, String nextWord, int frequency){
        this.word = word;
        this.nextWord = nextWord;
        this.frequency = frequency;
    }

    public void addFrequency(){frequency++;} //always increment beacuse method will only  be called on needed update

    public void setFrequency(int frequency){this.frequency = frequency;} //added so temperature algorithm can change weight
    //getter methods
    public String getWord(){return word;}
    public String getNextWord(){return nextWord;}
    public int getFrequency(){return frequency;}
}
