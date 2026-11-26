/*
 *  TemperatureGenerator class
 *
 * Extends the probabilistic generator class by overriding a class and changing how weights are
 * distributed.
 *
 *
 * Written by Gabriel Goble (GGG220000) for CS4488.0W1, Sentance-Builder Project,
 * November 5, 2026
 *
 * Updated by Andrew Park (AXP220253) for CS 4485.0W1, Sentence-Buiilder Project,
 * November 16, 2026
 */


package backend;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;

import java.sql.SQLException;
import java.util.*;

import static java.lang.Math.max;
import static java.lang.Math.pow;

//markov chain sentence generator that picks each word by its percentage
public class TemperatureGenerator extends ProbabilisticGenerator{
    private float temperature = 1.0f;

    public TemperatureGenerator() {
        super();
    }

    public TemperatureGenerator(DatabaseManager db) {
        super(db);
    }

    @Override
    public ArrayList<TransitionData> getTransitions(WordData currentWord) {
        //Get the original transitions weighted by frequency in training data
        ArrayList<TransitionData> transitions =  db.getTransitions(currentWord.getWord());
        if (transitions == null || transitions.isEmpty()) {
            return transitions;
        }

        //if temperature is sufficently low, greedily decode as always the most common word
        // to prevent divisions by zero / floating point overflow
        if(temperature <= 1e-4) {
            ArrayList<TransitionData> greedy = new ArrayList<>();
            TransitionData first = transitions.get(0);
            first.setFrequency(max(1, currentWord.getTotalFrequency()));
            greedy.add(first);
            return greedy;
        }

        float invertedTemperature = 1f/temperature;

        //First get the sum of the total transition frequency in the base data for later normalizing
        int baseTotal = 0;
        for(TransitionData transition : transitions)
            baseTotal += transition.getFrequency();

        //create a temporary Array to store the un-normalized weights post re-weighting
        ArrayList<Double> tempSpot = new ArrayList<Double>();
        double minValue = Double.MAX_VALUE;

        //Re-weight all transitions based on temperature. The re-weighting works by converting the frequency a word
        //appeared (ie 10 times) into a percentage (ie 10 / 1000 times) and then raising that percentage to the inverse
        //of the temperature. A high temperature value (like 5) equates to taking the 5th root of every percentage, this
        //weights all the percentages closer to one, since lower percentages can increase more, less likely words are effectively
        //weighted to be more likely. The inverse is true for very low percentages like .2.
        for(TransitionData transition : transitions) {
            double scaled = pow(((double)transition.getFrequency()) / baseTotal, invertedTemperature);

            //This check ensures that our minimum value is never so low that when we later normalize
            //by the minimum value (so that each item has a chance to appear at least once), we don't risk an int overflow
            if(scaled > 1f/Integer.MAX_VALUE)
                minValue = Math.min(minValue, scaled);

            tempSpot.add(scaled);
        }

        //I'm not really sure if this is possible but this is a dummy check just to make sure
        //that if the minimum value ever blows up really large (maybe due to a temperature that's miniscule)
        //that the generator defaults to greedily selecting the most common word
        if(minValue == Double.MAX_VALUE)
        {
            ArrayList<TransitionData> greedy = new ArrayList<>();
            TransitionData first = transitions.getFirst();
            first.setFrequency(max(1, currentWord.getTotalFrequency()));
            greedy.add(first);
            return greedy;
        }


        //Here is where all the probabilities get normalized based on the smallest value, values that
        //were too small earlier are still normalized but get set to zero due to integer casting.
        minValue = 1/minValue;
        for(int transitionId = 0; transitionId < transitions.size(); transitionId++) {
            transitions.get(transitionId).setFrequency((int)(tempSpot.get(transitionId) * minValue));
        }

        //previously we resorted the array but due to the temperature modification function being monotonic, the
        //order doesn't actually need to change.
        return transitions;
    }

//    @Override
//    public String getRandomNextWord(WordData currentWord)
//    {
//        if(db == null)
//            return null;
//        //get the list of possible next words
//        ArrayList<TransitionData> transitions =  getTransitions(currentWord);
//
//        int totalFrequency = 0;
//
//        for(TransitionData transition : transitions)
//            totalFrequency += transition.getFrequency();
//
//
//
//        //get a random number that will be associated with a specific word
//        int randomWord = random.nextInt(totalFrequency);
//        String nextWord = "";
//
//        //until our random number is reduced to zero, repeatedly subtract word weights
//        //from it, this ensures the probability a word is selected is proportional on its weight
//        for(TransitionData data : transitions) {
//            nextWord = data.getNextWord();
//            randomWord -= data.getFrequency();
//            if(randomWord <= 0) {
//                break;
//            }
//        }
//
//        //return the word
//        return nextWord;
//    }

    public void setTemperature(float temperature) {
        this.temperature = temperature;
    }

    public float getTemperature() {
        return this.temperature;
    }
}
