/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * TemperatureGenerator Class
 *
 * Extends ProbabilisticGenerator by overriding getTransitions() to apply
 * temperature scaling (p^(1/T)) to corpus bigram probabilities before sampling.
 * Low temperatures (T < 1.0) sharpen the distribution toward the most frequent
 * words (approaching greedy selection as T -> 0), T = 1.0 preserves baseline
 * corpus probabilities, and high temperatures (T > 1.0) flatten weights to
 * produce more varied, creative word choices.
 *
 * Written by Gabriel Goble (GGG220000) for CS 4485.0W1, Sentence-Builder Project,
 * starting November 5, 2026.
 * Updated by Andrew Park (AXP220253) for CS 4485.0W1, Sentence-Builder Project,
 * November 16, 2026.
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

import java.util.ArrayList;

import static java.lang.Math.max;
import static java.lang.Math.pow;

public class TemperatureGenerator extends ProbabilisticGenerator {
    // Sampling temperature controlling randomness: <1.0 conservative, 1.0 neutral, >1.0 creative
    private float temperature = 1.0f;

    /**
     * Constructs a TemperatureGenerator using DatabaseManager's default connection.
     */
    public TemperatureGenerator() {
        super();
    }

    /**
     * Constructs a TemperatureGenerator sharing an existing DatabaseManager instance.
     *
     * @param db Active DatabaseManager connection.
     */
    public TemperatureGenerator(DatabaseManager db) {
        super(db);
    }

    /**
     * Queries raw bigram transitions for currentWord and rescales their integer
     * frequencies according to the current temperature parameter so the parent class's
     * integer roulette-wheel sampler produces temperature-adjusted probabilities.
     *
     * @param currentWord The WordData representing the current word in the Markov chain.
     * @return List of TransitionData objects with temperature-adjusted integer weights.
     * @author Gabriel Goble (GGG220000), Andrew Park (AXP220253)
     * @DateWritten 11/05/2026 Updated: 11/16/2026
     */
    @Override
    public ArrayList<TransitionData> getTransitions(WordData currentWord) {
        // Fetch raw corpus transitions sorted descending by observed frequency
        ArrayList<TransitionData> transitions = db.getTransitions(currentWord.getWord());
        if (transitions == null || transitions.isEmpty()) {
            return transitions;
        }

        // When temperature is near zero, greedily select only the highest-frequency follower
        // to avoid division by zero and floating-point overflow in 1/temperature
        if (temperature <= 1e-4) {
            ArrayList<TransitionData> greedy = new ArrayList<>();
            TransitionData first = transitions.get(0);
            first.setFrequency(max(1, currentWord.getTotalFrequency()));
            greedy.add(first);
            return greedy;
        }

        float invertedTemperature = 1f / temperature;

        // Sum raw frequencies so each transition can be converted into a base probability
        int baseTotal = 0;
        for (TransitionData transition : transitions) {
            baseTotal += transition.getFrequency();
        }

        // Store unnormalized floating-point weights and track the smallest positive weight
        // so all weights can later be scaled back into positive integers
        ArrayList<Double> scaledWeights = new ArrayList<>();
        double minValue = Double.MAX_VALUE;

        // Re-weight each transition by raising its relative probability (freq / baseTotal)
        // to (1 / temperature). High temperature (e.g., 5.0 -> 5th root) pulls small
        // probabilities closer to 1.0, boosting rare words; low temperature (< 1.0)
        // suppresses rare words and concentrates weight on dominant transitions.
        for (TransitionData transition : transitions) {
            double scaled = pow(((double) transition.getFrequency()) / baseTotal, invertedTemperature);

            // Ignore values smaller than 1/Integer.MAX_VALUE when tracking minValue so that
            // normalizing by (1 / minValue) below will not overflow a 32-bit signed integer
            if (scaled > 1f / Integer.MAX_VALUE) {
                minValue = Math.min(minValue, scaled);
            }

            scaledWeights.add(scaled);
        }

        // Guard against extreme low-temperature underflow where every scaled probability falls
        // below the integer-normalization threshold; fall back to greedy top-word selection
        if (minValue == Double.MAX_VALUE) {
            ArrayList<TransitionData> greedy = new ArrayList<>();
            TransitionData first = transitions.getFirst();
            first.setFrequency(max(1, currentWord.getTotalFrequency()));
            greedy.add(first);
            return greedy;
        }

        // Normalize floating-point weights back into integer frequencies required by
        // ProbabilisticGenerator.getRandomNextWord(); underflowed entries truncate to 0
        // and no resort is needed because x^(1/T) preserves relative ordering monotonically
        double scaleFactor = 1.0 / minValue;
        for (int transitionIdx = 0; transitionIdx < transitions.size(); transitionIdx++) {
            transitions.get(transitionIdx).setFrequency((int) (scaledWeights.get(transitionIdx) * scaleFactor));
        }

        return transitions;
    }

    public void setTemperature(float temperature) {
        this.temperature = temperature;
    }

    public float getTemperature() {
        return this.temperature;
    }
}