/******************************************************************************
 * Sentence Builder - Main Application Entry Point and Shell (MainApp)
 *
 * This module serves as the root JavaFX application container for the Sentence
 * Builder desktop program. At startup, it attempts to connect to the local
 * MySQL/MariaDB database and load any previously imported vocabulary and
 * bi-gram transitions into shared application state; if MySQL is unreachable,
 * the application falls back gracefully to in-memory local demo mode.
 *
 * The primary window uses a BorderPane layout containing:
 * 1. Top Navigation Header: Application branding, database connection badge,
 *    live ingestion progress indicator, and an "+ Import .txt Corpus" button
 *    that parses Project Gutenberg files on a background daemon thread.
 * 2. Center Tab Workspace: Houses the three core views (Editor & Sentence
 *    Generator, Vocabulary & DB Explorer, and Reports & Duplicate Audit)
 *    sharing a single synchronized AppState instance.
 * 3. Bottom Status Bar: Bound reactively to AppState status messages.
 *
 * Written by Oudom Pach (OTP220001), Ayush Kafley (axk220167), and Gabriel
 * Goble (GGG220000) for CS 4485.001 (Senior Design Project) at The University
 * of Texas at Dallas, starting October 16, 2026.
 * Oudom Pach OTP220001 10/16/2026 Initial Creation: Root application container and JavaFX stage
 * Gabriel Goble GGG220000 11/28/2026 Revised: Utilizing an AI tool (Gemini) code was refactored into smaller
 *                                    routines for better readability and to ensure compliance with
 *                                    documentation standards. Prompt: Could you help refactor this code
 *                                    to 1. make it compliant with documentation standards and 2. breakdown
 *                                    the program into smaller routines for readability?
 ******************************************************************************/
package frontend;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Database.WordData;
import backend.Ingestion.CorpusRepository;
import backend.Ingestion.CorpusTokenizer;
import backend.Ingestion.DocumentMetadata;
import backend.Ingestion.GutenbergIngestor;
import backend.Ingestion.Token;
import frontend.state.AppState;
import frontend.views.EditorView;
import frontend.views.ReportsView;
import frontend.views.VocabularyView;
import javafx.application.Application;
import javafx.concurrent.Task;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.io.File;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;

public class MainApp extends Application {
    // Central shared state container passed to all three UI tabs
    private final AppState state = new AppState();
    private DatabaseManager databaseManager;
    private boolean isDatabaseConnected = false;

    // Immutable transfer object carrying parsed corpus results from worker thread to UI thread
    private record IngestionResult(
            DocumentMetadata metadata,
            String title,
            int totalWords,
            Collection<WordData> words,
            Collection<TransitionData> transitions,
            boolean savedToDatabase
    ) {}

    /**************************************************************************
     * Standard Java entry point that launches the JavaFX application runtime.
     *
     * @param args Command-line arguments forwarded to JavaFX.
     **************************************************************************/
    public static void main(String[] args) {
        launch(args);
    }

    /**************************************************************************
     * Initializes the database connection, assembles the primary BorderPane
     * layout with header, three-tab workspace, and status bar, applies the
     * dark stylesheet, and displays the main application window.
     *
     * @param primaryStage Top-level JavaFX stage provided by the runtime.
     **************************************************************************/
    @Override
    public void start(Stage primaryStage) {
        connectToDatabase();
        registerShutdownHook(primaryStage);

        BorderPane rootLayout = new BorderPane();
        rootLayout.setTop(buildHeader(primaryStage));
        rootLayout.setCenter(buildMainTabs());
        rootLayout.setBottom(buildStatusBar());

        Scene mainScene = new Scene(rootLayout, 1280, 800);
        var stylesheetUrl = getClass().getResource("/theme.css");
        if (stylesheetUrl != null) {
            mainScene.getStylesheets().add(Objects.requireNonNull(stylesheetUrl).toExternalForm());
        }

        primaryStage.setTitle("Sentence Builder");
        primaryStage.setMinWidth(1000);
        primaryStage.setMinHeight(700);
        primaryStage.setScene(mainScene);
        primaryStage.show();
    }

    /**************************************************************************
     * Attempts to connect to MySQL on startup and hydrate shared AppState;
     * falls back to local in-memory mode if the database is unavailable.
     **************************************************************************/
    private void connectToDatabase() {
        try {
            databaseManager = DatabaseManager.createDefault();
            isDatabaseConnected = true;
            state.loadFromDatabase(databaseManager);
        } catch (Exception dbEx) {
            isDatabaseConnected = false;
            databaseManager = null;
            state.setStatus("MySQL offline — running in local demo mode (" + dbEx.getMessage() + ")");
        }
    }

    /**************************************************************************
     * Registers a window close handler to cleanly release the JDBC database
     * connection when the user exits the application.
     *
     * @param primaryStage Primary application stage to monitor for close events.
     **************************************************************************/
    private void registerShutdownHook(Stage primaryStage) {
        primaryStage.setOnCloseRequest(closeEvent -> {
            if (databaseManager != null) {
                try {
                    databaseManager.close();
                } catch (Exception closeEx) {
                    System.err.println("Error closing database: " + closeEx.getMessage());
                }
            }
        });
    }

    /**************************************************************************
     * Creates the non-closable three-tab workspace container, injecting the
     * shared AppState instance into each view so all tabs remain synchronized.
     *
     * @return Configured TabPane containing Editor, Vocabulary, and Reports views.
     **************************************************************************/
    private TabPane buildMainTabs() {
        TabPane workspaceTabs = new TabPane();
        // Prevent closing tabs because each view represents a permanent application module
        workspaceTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        workspaceTabs.getTabs().addAll(
                new Tab("Editor & Sentence Generator", new EditorView(state).build()),
                new Tab("Vocabulary & DB Explorer", new VocabularyView(state).build()),
                new Tab("Reports & Duplicate Audit", new ReportsView(state).build())
        );
        return workspaceTabs;
    }

    /**************************************************************************
     * Creates the bottom status bar label and binds its text property to
     * AppState so status updates from any view appear automatically.
     *
     * @return Configured status bar Label.
     **************************************************************************/
    private Label buildStatusBar() {
        Label statusLabel = new Label();
        statusLabel.textProperty().bind(state.statusTextProperty());
        statusLabel.getStyleClass().add("status-bar");
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        return statusLabel;
    }

    /**************************************************************************
     * Constructs the top navigation header containing application branding,
     * the MySQL connection badge, live file ingestion progress indicators,
     * and the corpus import button.
     *
     * @param primaryStage Owner stage used when opening the file chooser dialog.
     * @return Configured HBox header bar.
     **************************************************************************/
    private Node buildHeader(Stage primaryStage) {
        Label brandTitle = UIFactory.label("Sentence Builder", "brand");
        VBox brandBox = new VBox(5,
                brandTitle,
                UIFactory.label("A little probability. Endless possibilities.", "muted"));

        Label connectionBadge = UIFactory.label(
                isDatabaseConnected ? "● MySQL Connected" : "○ MySQL Offline (Local Demo)",
                "badge");

        ProgressBar progressBar = new ProgressBar(0.0);
        progressBar.setMaxWidth(Double.MAX_VALUE);
        Label importingStatusLabel = UIFactory.label("Ingestion: Idle", "muted");
        Label parsedDetailsLabel = UIFactory.label("Select a Project Gutenberg .txt corpus to begin", "muted");
        VBox ingestionBox = new VBox(5, importingStatusLabel, progressBar, parsedDetailsLabel);
        ingestionBox.setPrefWidth(330);

        Button importButton = new Button("+ Import .txt Corpus");
        importButton.getStyleClass().add("primary");
        importButton.setOnAction(actionEvent ->
                promptAndImportCorpus(primaryStage, importButton, progressBar,
                        importingStatusLabel, parsedDetailsLabel));

        HBox headerRow = new HBox(22, brandBox, connectionBadge, UIFactory.spacer(), ingestionBox, importButton);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        headerRow.getStyleClass().add("header");
        return headerRow;
    }

    /**************************************************************************
     * Opens a file chooser filtered to .txt files and launches an asynchronous
     * background worker task to ingest the selected Project Gutenberg corpus.
     *
     * @param primaryStage         Owner stage for the modal FileChooser.
     * @param importButton         Trigger button disabled while ingestion runs.
     * @param progressBar          Progress bar bound to background byte progress.
     * @param importingStatusLabel Label displaying live worker status messages.
     * @param parsedDetailsLabel   Label displaying author and word count summary.
     **************************************************************************/
    private void promptAndImportCorpus(Stage primaryStage,
                                       Button importButton,
                                       ProgressBar progressBar,
                                       Label importingStatusLabel,
                                       Label parsedDetailsLabel) {
        FileChooser fileChooser = new FileChooser();
        File defaultDir = new File(System.getProperty("user.dir") + "/documents/project_gutenberg");
        if (defaultDir.exists()) {
            fileChooser.setInitialDirectory(defaultDir);
        }
        fileChooser.setTitle("Select Project Gutenberg Corpus");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("Project Gutenberg Text (*.txt)", "*.txt"));

        File selectedFile = fileChooser.showOpenDialog(primaryStage);
        if (selectedFile == null) {
            return;
        }

        importButton.setDisable(true);
        progressBar.setProgress(0.0);
        importingStatusLabel.setText("Opening: " + selectedFile.getName());
        parsedDetailsLabel.setText("Starting background ingestion...");

        Task<IngestionResult> ingestionTask = createIngestionTask(selectedFile);
        progressBar.progressProperty().bind(ingestionTask.progressProperty());
        importingStatusLabel.textProperty().bind(ingestionTask.messageProperty());

        ingestionTask.setOnSucceeded(succeedEvent ->
                handleIngestionSuccess(ingestionTask.getValue(), importButton, progressBar,
                        importingStatusLabel, parsedDetailsLabel));

        ingestionTask.setOnFailed(failEvent ->
                handleIngestionFailure(ingestionTask.getException(), importButton, progressBar,
                        importingStatusLabel, parsedDetailsLabel));

        // Mark worker as daemon so closing the window never leaves a background thread hanging
        Thread workerThread = new Thread(ingestionTask);
        workerThread.setDaemon(true);
        workerThread.start();
    }

    /**************************************************************************
     * Creates a JavaFX background Task that validates metadata, checks for
     * duplicate imports, tokenizes the corpus while reporting byte progress,
     * and batch-persists words and bi-grams to MySQL when connected.
     *
     * @param corpusFile Selected Project Gutenberg text file.
     * @return Configured Task producing an IngestionResult on completion.
     **************************************************************************/
    private Task<IngestionResult> createIngestionTask(File corpusFile) {
        return new Task<>() {
            @Override
            protected IngestionResult call() throws Exception {
                updateMessage("Opening " + corpusFile.getName() + "...");
                updateProgress(0, 100);

                GutenbergIngestor ingestor = new GutenbergIngestor();
                if (!ingestor.openFile(corpusFile.getAbsolutePath())) {
                    throw new IOException("File not found or cannot be opened: " + corpusFile.getName());
                }

                updateMessage("Extracting metadata...");
                if (!ingestor.extractMetadata()) {
                    throw new IOException("Project Gutenberg metadata extraction failed: " + corpusFile.getName());
                }

                DocumentMetadata metadata = ingestor.getMetadata();
                String bookTitle = (metadata.getTitle() != null && !metadata.getTitle().isBlank())
                        ? metadata.getTitle()
                        : corpusFile.getName();

                // Reject duplicate books before tokenizing to prevent inflating corpus frequencies
                if (isDatabaseConnected && databaseManager != null && databaseManager.hasImportedFile(bookTitle)) {
                    throw new IllegalStateException(
                            "Corpus \"" + bookTitle + "\" has already been imported into the database.");
                }

                updateMessage("Tokenizing & analyzing " + bookTitle + "...");
                CorpusTokenizer tokenizer = new CorpusTokenizer(ingestor);

                // Accumulate counts in memory maps so MySQL receives one batch insert instead of per-word queries
                Map<String, WordData> wordMap = new HashMap<>();
                Map<String, TransitionData> transitionMap = new HashMap<>();
                long totalBytes = metadata.getSizeBytes() > 0 ? metadata.getSizeBytes() : corpusFile.length();

                // Wrap the token stream to update the UI progress bar every 1,000 tokens without flooding FX
                Iterator<Token> trackedTokens = new Iterator<>() {
                    int tokensSeen = 0;

                    @Override
                    public boolean hasNext() {
                        return tokenizer.hasNext();
                    }

                    @Override
                    public Token next() {
                        Token nextToken = tokenizer.next();
                        if (++tokensSeen % 1000 == 0) {
                            long bytesRead = ingestor.getBytesRead();
                            updateProgress(bytesRead, totalBytes);
                            updateMessage(String.format("Ingesting: %,d words (%,d KB)...",
                                    tokensSeen, bytesRead / 1024));
                        }
                        return nextToken;
                    }
                };

                int totalWords = CorpusRepository.getTokens(trackedTokens, wordMap, transitionMap);

                boolean savedToDb = false;
                if (isDatabaseConnected && databaseManager != null) {
                    updateMessage(String.format("Persisting %,d words and %,d bi-grams to MySQL...",
                            wordMap.size(), transitionMap.size()));
                    databaseManager.batchAdd(wordMap.values(), transitionMap.values());
                    databaseManager.addImportedFile(bookTitle, totalWords);
                    savedToDb = true;
                }

                return new IngestionResult(
                        metadata, bookTitle, totalWords,
                        wordMap.values(), transitionMap.values(), savedToDb);
            }
        };
    }

    /**************************************************************************
     * Unbinds progress controls, updates header metadata labels, and merges
     * newly parsed corpus statistics into shared AppState after a successful
     * background import.
     *
     * @param result               Parsed words, transitions, and book metadata.
     * @param importButton         Import button to re-enable.
     * @param progressBar          Progress bar to unbind and set to 100%.
     * @param importingStatusLabel Status label to unbind and display completion.
     * @param parsedDetailsLabel   Details label displaying author and word count.
     **************************************************************************/
    private void handleIngestionSuccess(IngestionResult result,
                                        Button importButton,
                                        ProgressBar progressBar,
                                        Label importingStatusLabel,
                                        Label parsedDetailsLabel) {
        progressBar.progressProperty().unbind();
        importingStatusLabel.textProperty().unbind();
        importButton.setDisable(false);
        progressBar.setProgress(1.0);

        DocumentMetadata metadata = result.metadata();
        importingStatusLabel.setText("Imported: " + result.title() + " — 100%");
        parsedDetailsLabel.setText(String.format("Author: %s (Book #%d) · %,d words parsed",
                metadata.getAuthor() != null ? metadata.getAuthor() : "Unknown",
                metadata.getBookNumber(),
                result.totalWords()));

        state.applyIngestedCorpus(
                result.title(),
                result.totalWords(),
                metadata.getSizeBytes(),
                result.words(),
                result.transitions());

        state.setStatus(result.savedToDatabase()
                ? "Corpus saved to MySQL and loaded into memory: " + result.title()
                : "Corpus loaded into memory (local offline mode): " + result.title());
    }

    /**************************************************************************
     * Unbinds progress controls, resets the progress bar, logs the error to
     * the status bar, and displays a warning dialog when corpus import fails.
     *
     * @param error                Exception thrown by the ingestion worker task.
     * @param importButton         Import button to re-enable.
     * @param progressBar          Progress bar to unbind and reset to 0%.
     * @param importingStatusLabel Status label to unbind and mark as failed.
     * @param parsedDetailsLabel   Details label displaying the error message.
     **************************************************************************/
    private void handleIngestionFailure(Throwable error,
                                        Button importButton,
                                        ProgressBar progressBar,
                                        Label importingStatusLabel,
                                        Label parsedDetailsLabel) {
        progressBar.progressProperty().unbind();
        importingStatusLabel.textProperty().unbind();
        importButton.setDisable(false);
        progressBar.setProgress(0.0);

        String errorMessage = (error != null) ? error.getMessage() : "Unknown error during ingestion";
        importingStatusLabel.setText("Import failed");
        parsedDetailsLabel.setText(errorMessage);
        state.setStatus("Unable to read file: " + errorMessage);

        Alert warningDialog = new Alert(Alert.AlertType.WARNING, errorMessage, ButtonType.OK);
        warningDialog.setTitle("Import Notice");
        warningDialog.setHeaderText("Corpus Ingestion Notice");
        warningDialog.showAndWait();
    }
}