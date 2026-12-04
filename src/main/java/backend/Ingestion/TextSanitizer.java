/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * Text Sanitizer Class
 *
 * Provides static utility methods for normalizing raw corpus text and user-entered
 * sentences before tokenization. Converts hyphens/em-dashes into word separators,
 * strips punctuation, lowercases all characters using Locale.ROOT, and collapses
 * all Unicode whitespace runs into single ASCII spaces so downstream tokenizers
 * can split reliably on space delimiters.
 *
 * Written by Gabriel Goble (GGG220000) for CS4485.0W1, Sentence-Builder Project,
 * starting October 20, 2026.
 * Edits made by Yaseen Hafid (yxh190036) on 11/06/2026.
 * Documentation updated by Gabriel Goble (GGG220000) on December 1, 2026 with
 * the assistance of an AI tool (Google Gemini). Prompt Used: "Audit the
 *                                 Java source files in the Sentence-Builder repository against
 *                                 Prof. John Cole's High-Level Language Documentation Standards
 *                                 (rules 1–10). For each file, identify missing or inaccurate
 *                                 module/method headers, single-character loop/index variables,
 *                                 and inline comments that describe what the code does rather than
 *                                 why, and rewrite the files with complete module headers, Javadoc
 *                                 input/output descriptions, searchable loop variable names, and
 *                                 'why'-focused inline comments without altering functional behavior."
 ***************************************************************************** */

package backend.Ingestion;

import java.util.Locale;

public class TextSanitizer {

    /**
     * Normalizes raw input text into space-delimited lowercase alphanumeric words.
     *
     * @param text The raw sentence or string to sanitize.
     * @return A cleaned, lowercase string with punctuation removed and single spaces
     *         between words.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public static String sanitize(String text) {
        // Convert hyphens and em-dashes to spaces first so hyphenated compounds
        // split into separate vocabulary words rather than fusing together
        text = text.replaceAll("[-—]", " ");

        // Strip all remaining punctuation symbols before case folding
        String sanitizedString = removePunctuation(text);

        // Use Locale.ROOT so case conversion is consistent across system locales
        sanitizedString = sanitizedString.toLowerCase(Locale.ROOT);

        // Trim leading/trailing whitespace and collapse tabs/newlines/multi-spaces
        // into a single ASCII space because CorpusTokenizer splits strictly on " "
        sanitizedString = sanitizedString.strip();
        sanitizedString = sanitizedString.replaceAll("\\p{javaWhitespace}+", " ");
        return sanitizedString;
    }

    /**
     * Filters out all non-alphanumeric, non-whitespace characters from the input.
     * Retains only letters, digits, and whitespace so punctuation marks do not
     * create duplicate vocabulary entries (e.g., "word." vs "word").
     *
     * @param text The text from which punctuation should be stripped.
     * @return A string containing only letters, digits, and whitespace characters.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    private static String removePunctuation(String text) {
        StringBuilder cleanedText = new StringBuilder();

        // Inspect each character and retain only word characters or whitespace
        // so punctuation does not pollute Markov word keys
        for (int charIdx = 0; charIdx < text.length(); charIdx++) {
            char currentChar = text.charAt(charIdx);
            if (Character.isWhitespace(currentChar) || Character.isLetterOrDigit(currentChar)) {
                cleanedText.append(currentChar);
            }
        }
        return cleanedText.toString();
    }
}