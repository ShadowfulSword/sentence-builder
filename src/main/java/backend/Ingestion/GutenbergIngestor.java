/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * GutenbergIngestor Class
 *
 * Streams and parses plain-text Project Gutenberg eBooks. Opens a file via
 * BufferedReader, extracts bibliographic metadata (title, author, release date,
 * eBook ID, and byte size) from the Gutenberg header, skips boilerplate license
 * headers and footers, splits paragraphs into individual sentences while
 * respecting common abbreviations, and yields sanitized sentences on demand.
 * Implements AutoCloseable so callers can deterministically release file handles.
 *
 * Written by Gabriel Goble (GGG220000) for CS4485.0W1, Sentence-Builder Project,
 * starting October 16, 2026.
 * Edited by Yaseen Hafid (yxh190036) on 11/06/2026 (issue #18).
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

package backend.Ingestion;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class GutenbergIngestor implements AutoCloseable {
    // Stores bibliographic metadata parsed from the eBook header
    private final DocumentMetadata metadata;
    // Active file stream reader for sequential line-by-line consumption
    private BufferedReader bufferedReader;
    // Unprocessed text remaining from the most recently buffered paragraph
    private String currentParagraph;
    // True once the physical EOF or Gutenberg footer marker has been reached
    private boolean eof = false;
    // Cumulative character/byte count read so far, used to report ingestion progress
    private long bytesRead = 0;

    // Marker denoting the start of Project Gutenberg's legal footer; ingestion stops here
    // so license boilerplate does not pollute the corpus vocabulary
    private static final String END_MARKER = "*** END OF THE PROJECT GUTENBERG EBOOK";

    // Matches terminal punctuation (. ! ? ;) used to identify paragraph validity and sentence bounds
    private final Pattern punctuationPattern = Pattern.compile("[.!?;]");

    // Lowercase honorifics and abbreviations whose trailing periods must not trigger sentence splits
    public static final Set<String> ABBREVIATIONS = new HashSet<>(Arrays.asList(
            "mr", "mrs", "ms", "dr", "prof", "sr", "jr",
            "vs", "etc", "ie", "eg", "inc", "ltd", "co"
    ));

    /**
     * Initializes an empty GutenbergIngestor ready to open a file via openFile().
     *
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/16/2026
     */
    public GutenbergIngestor() {
        metadata = new DocumentMetadata();
        currentParagraph = "";
    }

    /**
     * Opens the text file at the specified path and records its byte size in metadata.
     *
     * @param filename The file system path of the Project Gutenberg text file to open.
     * @return True if the file was opened successfully; false if missing or unreadable.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/16/2026
     */
    public boolean openFile(String filename) {
        Path path = Paths.get(filename);

        try {
            // Open a buffered character stream and capture total file size for progress tracking
            bufferedReader = Files.newBufferedReader(path);
            metadata.setSizeBytes(Files.size(path));
        } catch (Exception e) {
            // Return false instead of throwing so UI callers can report invalid paths cleanly
            return false;
        }
        return true;
    }

    /**
     * Scans the Project Gutenberg file header for Title, Author, Release date, and
     * eBook ID, advances the stream past the "*** START" delimiter, and populates metadata.
     *
     * @return True if all required header fields and the start marker were found and valid;
     *         false if the file is malformed or missing required Gutenberg metadata.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/16/2026
     */
    public boolean extractMetadata() {
        // Scan sequentially for required Gutenberg header fields before the book body begins
        String title = findLine("Title:");
        String author = findLine("Author:");
        String release = findLine("Release date:");
        if (title == null || author == null || release == null) {
            return false;
        }

        // Parse the release date and bracketed eBook number from format: "Release date: Month Day, Year [eBook #1234]"
        int dateStart = release.indexOf(':') + 1;
        int dateEnd = release.indexOf('[', dateStart);
        int numberStart = release.indexOf('#', dateEnd);
        int numberEnd = release.indexOf(']', numberStart);
        if (dateEnd < 0 || numberStart < 0 || numberEnd < 0) {
            return false;
        }

        int bookNumber;
        try {
            bookNumber = Integer.parseInt(release.substring(numberStart + 1, numberEnd).strip());
        } catch (NumberFormatException e) {
            return false;
        }

        // Advance the reader past the Gutenberg header delimiter so subsequent reads start at story text
        if (findLine("*** START OF THE PROJECT GUTENBERG EBOOK") == null) {
            return false;
        }

        // Store cleaned metadata values once all header validations succeed
        metadata.setTitle(title.substring(title.indexOf(':') + 1).strip());
        metadata.setAuthor(author.substring(author.indexOf(':') + 1).strip());
        metadata.setDate(release.substring(dateStart, dateEnd).strip());
        metadata.setBookNumber(bookNumber);
        return true;
    }

    /**
     * Advances through the file line by line until a line containing the target marker is found.
     *
     * @param marker The substring marker to locate in the stream.
     * @return The matching line, or null if EOF is reached before finding the marker.
     * @author Yaseen Hafid (yxh190036)
     * @DateWritten 11/06/2026
     */
    private String findLine(String marker) {
        String line;
        // Consume lines sequentially until the marker appears or the stream ends
        while ((line = getNextLine()) != null) {
            if (line.contains(marker)) {
                return line;
            }
        }
        return null;
    }

    /**
     * Returns the DocumentMetadata object populated for the current file.
     *
     * @return The stored DocumentMetadata instance.
     */
    public DocumentMetadata getMetadata() {
        return metadata;
    }

    /**
     * Extracts and removes the next complete sentence from currentParagraph by scanning
     * for terminal punctuation while skipping periods belonging to known abbreviations.
     *
     * @return The raw, unsanitized substring for the next sentence in currentParagraph.
     * @author Yaseen Hafid (yxh190036)
     * @DateWritten 11/06/2026
     */
    private String grabSentence() {
        Matcher matcher = punctuationPattern.matcher(currentParagraph);
        int endOffset = currentParagraph.length();

        // Find the first terminal punctuation mark that is not part of a known abbreviation
        while (matcher.find()) {
            int punctuationIdx = matcher.start();
            if (currentParagraph.charAt(punctuationIdx) == '.' && isAbbreviation(punctuationIdx + 1)) {
                continue;
            }
            endOffset = punctuationIdx + 1;
            break;
        }

        // Slice out the matched sentence and retain the remainder of the paragraph for future calls
        String sentence = currentParagraph.substring(0, endOffset);
        currentParagraph = currentParagraph.substring(endOffset);
        return sentence;
    }

    /**
     * Reads lines from the file until a non-empty paragraph containing terminal punctuation
     * is assembled, storing it in currentParagraph. Stops when EOF or END_MARKER is reached.
     *
     * @author Yaseen Hafid (yxh190036)
     * @DateWritten 11/06/2026
     */
    private void grabParagraph() {
        while (!eof) {
            // Skip blank lines separating paragraphs
            String line = getNextLine();
            while (line != null && line.isBlank()) {
                line = getNextLine();
            }

            // Concatenate consecutive non-blank lines into a single paragraph until a blank line
            // or the Project Gutenberg legal footer is encountered
            StringBuilder paragraph = new StringBuilder();
            while (line != null && !line.isBlank() && !line.contains(END_MARKER)) {
                paragraph.append(' ').append(line);
                line = getNextLine();
            }

            // Mark EOF if we hit physical end-of-file or the Gutenberg legal footer
            eof = (line == null || line.contains(END_MARKER));

            // Discard punctuation-free blocks (e.g., chapter headings or section titles) so only
            // actual prose sentences enter the Markov model
            if (punctuationPattern.matcher(paragraph).find()) {
                currentParagraph = paragraph.toString();
                return;
            }
        }
        currentParagraph = "";
    }

    /**
     * Checks whether the word immediately preceding a period at (index - 1) is a known
     * honorific or abbreviation (such as "Mr." or "Dr.") that should not end a sentence.
     *
     * @param index The character index immediately following the period '.' in currentParagraph.
     * @return True if the word before the period is in ABBREVIATIONS; false otherwise.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/16/2026
     */
    private boolean isAbbreviation(int index) {
        StringBuilder wordBeforePeriod = new StringBuilder();

        // Start at index - 2 because index points to the character after the period and
        // index - 1 is the period itself; walk backward until whitespace or start of string
        for (int charIdx = index - 2; charIdx >= 0; charIdx--) {
            char currentChar = currentParagraph.charAt(charIdx);
            if (!Character.isWhitespace(currentChar)) {
                wordBeforePeriod.append(currentChar);
            } else {
                break;
            }
        }

        // Reverse the backward-collected characters and check against known abbreviations
        wordBeforePeriod.reverse();
        return ABBREVIATIONS.contains(wordBeforePeriod.toString().toLowerCase(Locale.ROOT));
    }

    /**
     * Retrieves and sanitizes the next non-blank sentence from the opened eBook.
     *
     * @return The next sanitized sentence string, or null when the entire book has been consumed.
     * @author Yaseen Hafid (yxh190036)
     * @DateWritten 11/06/2026
     */
    public String getSanitizedSentence() {
        while (true) {
            // Refill the paragraph buffer whenever all sentences in the current paragraph are consumed
            if (currentParagraph.isBlank()) {
                grabParagraph();
            }
            // If no more valid paragraphs exist in the file, signal end of corpus
            if (currentParagraph.isBlank()) {
                return null;
            }

            // Sanitize the extracted sentence and skip any sentence that becomes empty after stripping punctuation
            String sentence = TextSanitizer.sanitize(grabSentence());
            if (!sentence.isBlank()) {
                return sentence;
            }
        }
    }

    /**
     * Closes the underlying BufferedReader so file locks are released cleanly.
     *
     * @throws IOException If an I/O error occurs while closing the reader.
     * @author Yaseen Hafid (yxh190036)
     * @DateWritten 11/06/2026
     */
    @Override
    public void close() throws IOException {
        if (bufferedReader != null) {
            bufferedReader.close();
        }
    }

    /**
     * Returns the cumulative number of characters/bytes read from the file so far.
     *
     * @return Total bytes read from the source stream.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public long getBytesRead() {
        return bytesRead;
    }

    /**
     * Reads the next line from the source file and increments the bytesRead progress counter.
     *
     * @return The next line of text, or null on EOF or I/O error.
     * @author Gabriel Goble (GGG220000)
     * @DateWritten 10/20/2026
     */
    public String getNextLine() {
        try {
            String line = bufferedReader.readLine();
            // readLine() returns null at EOF, so increment bytesRead only when a valid line is returned
            if (line != null) {
                bytesRead += line.length();
            }
            return line;
        } catch (IOException e) {
            return null;
        }
    }
}