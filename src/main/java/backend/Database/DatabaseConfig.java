/* CS 4485.0W1 - Senior Design Project
 * DatabaseConfig Class
 *
 * Creates the configuration for connecting to the database with
 * environment variables. These default to the fallback variables should no
 * new config be required.
 *
 *
 * Written by Ayush Kafley (axk220167) for CS4485.0W1, Sentence-Builder Project,
 * starting November 4, 2026
 */

package backend.Database;
import java.sql.SQLException;

public final class DatabaseConfig {
    private DatabaseConfig() {}

    //returns the env variable's val or a default
    private static String env(String name, String fallback){
        String val = System.getenv(name);
        return (val == null || val.isBlank() ? fallback : val);
    }

    //open a new connection using the env files. the caller is responsible for closing it
    //please use try-with-resources
    public static DatabaseManager open() throws SQLException {
        String FALLBACK_URL = "jdbc:mysql://localhost:3306/sentence_builder?rewriteBatchedStatements=true";
        String FALLBACK_USER = "root";
        String FALLBACK_PASSWORD = "";
        return new DatabaseManager(
                env("SB_DB_URL", FALLBACK_URL),
                env("SB_DB_USER", FALLBACK_USER),
                env("SB_DB_PASSWORD", FALLBACK_PASSWORD));
    }

}
