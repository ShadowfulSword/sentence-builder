# Sentence Builder

A Java-based desktop application for text ingestion, Markov-chain/probabilistic sentence generation, and intelligent autocomplete. Built with a JavaFX frontend and a relational database backend, this tool allows users to ingest large corpora (such as Project Gutenberg texts), analyze vocabulary statistics, and generate sentences using probabilistic and temperature-controlled algorithms.

---

## Table of Contents
- [Features](#features)
- [Project Structure](#project-structure)
- [Prerequisites](#prerequisites)
- [Database Setup & Connection](#database-setup--connection)
- [Building and Running the Application](#building-and-running-the-application)
- [Running Tests](#running-tests)

---

## Features

* **Corpus Ingestion:** Built-in `GutenbergIngestor`, `TextSanitizer`, and `CorpusTokenizer` to clean, parse, and import `.txt` files (pre-loaded with classic literature like *Moby Dick*, *Frankenstein*, *The Great Gatsby*, and *Sherlock Holmes*).
* **Multiple Generation Engines:**
  * **Probabilistic Generator:** Generates text based on transition frequencies learned from the ingested corpus.
  * **Temperature Generator:** Adjusts randomness/creativity in word selection using temperature scaling.
  * **Autocomplete Engine:** Provides real-time next-word predictions as you type.
* **Interactive Desktop UI:**
  * **Editor View:** Write text with live autocomplete suggestions and sentence generation tools.
  * **Vocabulary View:** Explore ingested words, follower frequencies, and transition probabilities.
  * **Reports View:** View corpus statistics, imported file history, and saved generated sentences.

---

## Project Structure

```text
sentence-builder-dev/
├── documents/project_gutenberg/   # Sample corpus text files for ingestion
├── docs/                          # Documentation (including database test notes)
├── src/
│   ├── main/
│   │   ├── java/
│   │   │   ├── backend/
│   │   │   │   ├── Database/      # DB connection, schema SQL, and data models
│   │   │   │   ├── Ingestion/     # Text sanitization, tokenization, and Gutenberg parser
│   │   │   │   └── *.java         # Autocomplete, Probabilistic, and Temperature generators
│   │   │   └── frontend/
│   │   │       ├── state/         # Application state management (AppState.java)
│   │   │       ├── views/         # UI screens (Editor, Reports, Vocabulary)
│   │   │       └── *.java         # JavaFX entry points (Launcher, MainApp, DbRunner)
│   │   └── resources/             # CSS styling (theme.css)
│   └── test/                      # Unit and integration tests (JUnit)
└── pom.xml                        # Maven build and dependency configuration
```

---

## Prerequisites

* **Java Development Kit (JDK):** JDK 17 or higher (compatible with your `pom.xml` configuration).
* **Apache Maven:** For dependency management and building the project.
* **Relational Database:** A running SQL database server (e.g., MySQL, MariaDB, or PostgreSQL—check `pom.xml` for the specific JDBC driver configured).

---

## Database Setup & Connection

The application persists vocabulary words, word-to-word transition frequencies, imported document metadata, and generated sentences in a relational database.

### 1. Initialize the Database Schema
1. Create a new database/schema on your database server (e.g., `sentence_builder`).
2. Locate the SQL schema file in the repository:
   ```text
   src/main/java/backend/Database/sentance-builder-table.sql
   ```
3. Execute the contents of `sentance-builder-table.sql` against your newly created database to generate the required tables (such as words, followers/transitions, imported files, and generated sentences).

### 2. Configure Database Credentials
Database connection settings are managed in:
```text
src/main/java/backend/Database/DatabaseConfig.java
```

There are two main options for setting the credentials to connect to the database. 

1. In IntelliJ (or other IDE that supports environment variables) set the following environment variables.
* **SB_DB_URL:** e.g., `jdbc:mysql://localhost:3306/sentence_builder` (or your respective JDBC dialect)
* **SB_DB_USER:** Your database user
* **SB_DB_PASSWORD:** Your database password

2. 
Open `DatabaseManager.java` and ensure the connection parameters match your local or remote database instance:
* **DB_URL:** e.g., `jdbc:mysql://localhost:3306/sentence_builder` (or your respective JDBC dialect)
* **DEFAULT_USER:** Your database user
* **DEFAULT_PASSWORD:** Your database password

Then open `DatabaseConfig.java` and ensure the connection parameters match your local or remote database instance:
* **FALLBACK_URL:** e.g., `jdbc:mysql://localhost:3306/sentence_builder` (or your respective JDBC dialect)
* **FALLBACK_USER:** Your database user
* **FALLBACK_PASSWORD:** Your database password

*(Note: If `DatabaseConfig.java` reads from environment variables or a `.properties` file, make sure those variables are exported in your system/IDE run configuration before launching).*

### 3. Verify the Connection
You can test the database connection independently of the full UI by running the database utility runner:
```bash
mvn compile exec:java -Dexec.mainClass="frontend.DbRunner"
```
Alternatively, inspect `docs/database-tests.md` for additional database setup and verification steps.

---

## Building and Running the Application

1. **Clone the repository:**
   ```bash
   git clone https://github.com/shadowfulsword/sentence-builder.git
   cd sentence-builder/sentence-builder-dev
   ```

2. **Compile the project with Maven:**
   ```bash
   mvn clean compile
   ```

3. **Launch the JavaFX Application:**
   Use `Launcher.java` as the main entry point (this ensures JavaFX modules load properly):
   ```bash
   mvn javafx:run
   ```
   *(Or run `frontend.Launcher` directly from your IDE).*

4. **Ingest Initial Data:**
   Once the application opens, navigate to the ingestion/vocabulary section and import one or more `.txt` files from the `documents/project_gutenberg/` directory to populate your database with transition data.

---

## Running Tests

The project includes unit tests for the generators/sanitizers as well as database integration tests (`DatabaseManagerIT.java`).

* **Run standard unit tests:**
  ```bash
  mvn test
  ```

* **Run integration tests (requires an active database connection):**
  ```bash
  mvn verify
  ```
