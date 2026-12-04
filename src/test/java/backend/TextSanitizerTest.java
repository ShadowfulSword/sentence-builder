/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * TextSanitizerTest Class
 *
 * JUnit 5 unit tests verifying TextSanitizer.sanitize() behavior across
 * punctuation stripping, lowercase normalization, whitespace trimming and
 * collapsing, contraction handling, and empty/blank string inputs.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 26, 2026 with the assistance of an AI tool.
 * Prompt Used:
 *      "I just integrated JUnit 5 into our Sentence Builder project and need a
 *      starter test class TextSanitizerTest.java for
 *      backend.Ingestion.TextSanitizer. Write unit tests for
 *      TextSanitizer.sanitize() covering: removing standard punctuation and
 *      lowercasing letters (including digits like 2026), trimming
 *      leading/trailing spaces and collapsing multiple spaces into single spaces,
 *      handling contractions like \"don't\" and \"error's\" based on the current
 *      isLetterOrDigit filtering (removing apostrophes), and returning an empty
 *      string for empty or whitespace-only inputs."
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package backend;

import backend.Ingestion.TextSanitizer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class TextSanitizerTest {
    /**
     * Verifies that standard punctuation marks are removed and uppercase letters
     * are folded to lowercase.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/26/2026
     */
    @Test
    public void testSanitizeRemovesPunctuationAndLowercases() {
        String input = "Hello, World! Welcome to 2026.";
        String expected = "hello world welcome to 2026";
        assertEquals(expected, TextSanitizer.sanitize(input), "Should remove punctuation and lowercase all letters.");
    }

    /**
     * Verifies that leading/trailing whitespace is trimmed and consecutive spaces
     * are collapsed into single ASCII spaces for downstream tokenization.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/26/2026
     */
    @Test
    public void testSanitizeTrimsAndCollapsesWhitespace() {
        String input = "   Too   many    spaces   here.   ";
        String expected = "too many spaces here";
        assertEquals(expected, TextSanitizer.sanitize(input), "Should trim edges and collapse multiple spaces into one.");
    }

    /**
     * Verifies that apostrophes in contractions are stripped according to the
     * alphanumeric filtering contract in TextSanitizer.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/26/2026
     */
    @Test
    public void testSanitizeHandlesContractions() {
        String input = "We don't want any error's.";
        String expected = "we dont want any errors";
        assertEquals(expected, TextSanitizer.sanitize(input), "Should remove apostrophes based on current isLetterOrDigit implementation.");
    }

    /**
     * Verifies that empty or whitespace-only inputs produce an empty string so
     * blank tokens are never emitted.
     *
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/26/2026
     */
    @Test
    public void testSanitizeEmptyOrBlankString() {
        assertEquals("", TextSanitizer.sanitize(""), "Empty string should return empty string.");
        assertEquals("", TextSanitizer.sanitize("     "), "Blank string should return empty string.");
    }
}