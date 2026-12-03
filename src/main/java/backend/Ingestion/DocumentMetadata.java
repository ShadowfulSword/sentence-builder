/* *****************************************************************************
 * Document Metadata Class
 *
 * Stores bibliographic and file metadata parsed from a Project Gutenberg
 * eBook header (title, author, release date, Gutenberg eBook ID number, and
 * file size in bytes). Populated by GutenbergIngestor.extractMetadata() and
 * used to prevent duplicate file imports into the database.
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

public class DocumentMetadata {
    private String title;       // Book title parsed from the "Title:" header line
    private String author;      // Author name parsed from the "Author:" header line
    private String releaseDate; // Release date string parsed before the eBook ID bracket
    private int bookNumber;     // Project Gutenberg's internal numeric eBook identifier
    private long sizeBytes;     // Total file size on disk in bytes

    /**
     * Default constructor creating an empty metadata container before header parsing.
     */
    public DocumentMetadata() {}

    /**
     * Constructs a populated DocumentMetadata record.
     *
     * @param title       Book title from the Gutenberg header.
     * @param author      Author name from the Gutenberg header.
     * @param releaseDate Release date string from the Gutenberg header.
     * @param bookNumber  Project Gutenberg numeric eBook ID.
     * @param sizeBytes   Total size of the source file in bytes.
     */
    public DocumentMetadata(String title, String author, String releaseDate, int bookNumber, long sizeBytes) {
        this.title = title;
        this.author = author;
        this.releaseDate = releaseDate;
        this.bookNumber = bookNumber;
        this.sizeBytes = sizeBytes;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public String getDate() {
        return releaseDate;
    }

    public void setDate(String date) {
        this.releaseDate = date;
    }

    public int getBookNumber() {
        return bookNumber;
    }

    public void setBookNumber(int bookNumber) {
        this.bookNumber = bookNumber;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }

    public void setSizeBytes(long sizeBytes) {
        this.sizeBytes = sizeBytes;
    }
}