/******************************************************************************
 * Sentence Builder - Corpus Health and Duplicate Audit View (ReportsView)
 *
 * This module implements the reporting and analytics tab for the Sentence
 * Builder desktop application. It displays three primary sections:
 * 1. Top KPI Summary Row: Four metric cards showing total unique vocabulary,
 *    total bi-gram pairs, most frequent sentence-starting word, and the
 *    overall duplicate generation rate.
 * 2. Generated Sentence History Panel: A searchable, filterable table logging
 *    all generated sentences, timestamps, and algorithms, highlighting
 *    repeated outputs with custom CSS status badges.
 * 3. Imported Corpus Files Panel: A table listing all ingested Project
 *    Gutenberg text files, their word counts, and import timestamps, paired
 *    with a manual database refresh trigger.
 *
 * Written by Oudom Pach (OTP220001) and Ayush Kafley (axk220167) for
 * CS 4485.0W1 (Senior Design Project) at The University of Texas at Dallas,
 * starting October 20, 2026.
 * Oudom Pach OTP220001 10/20/2026
 * Ayush Kafly axk220167 11/05/2026
 * Gabriel Goble GGG220000 11/20/2026 Revised: Updated UI to have the two report tables side by side instead
 *                                             of stacked vertically to fix tables being too thin.
 * Gabriel Goble GGG220000 11/28/2026 Revised: Utilizing an AI tool (Gemini) code was refactored into smaller
 *                                             routines for better readability and to ensure compliance with
 *                                             documentation standards. Prompt: Could you help refactor this code
 *                                             to 1. make it compliant with documentation standards and 2. breakdown
 *                                             the program into smaller routines for readability?
 ******************************************************************************/
package frontend.views;

import backend.Database.DatabaseManager;
import frontend.DbRunner;
import frontend.UIFactory;
import frontend.state.AppState;
import frontend.state.AppState.CorpusItem;
import frontend.state.AppState.LogItem;
import frontend.state.AppState.WordItem;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;

public class ReportsView {
    private final AppState state;
    private final DbRunner dbRunner; // Executes DB queries off the JavaFX UI thread to prevent freezes

    private final ObservableList<CorpusItem> importedFiles = FXCollections.observableArrayList();
    private final ObservableList<LogItem> sentenceHistory = FXCollections.observableArrayList();
    // Cache per-sentence counts in a map so TableView cell rendering performs O(1) duplicate lookups
    private final Map<String, Long> sentenceCounts = new HashMap<>();

    private final Label vocabularyLabel = UIFactory.label("", "metric");
    private final Label bigramsLabel = UIFactory.label("", "metric");
    private final Label topStarterLabel = UIFactory.label("", "metric");
    private final Label duplicateRateLabel = UIFactory.label("", "metric");

    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy h:mm a");

    /**************************************************************************
     * Constructs the ReportsView with shared application state and initializes
     * the asynchronous database runner.
     *
     * @param state Shared application state holding corpus metrics and logs.
     **************************************************************************/
    public ReportsView(AppState state) {
        this.state = state;
        this.dbRunner = new DbRunner(state);
    }

    /**************************************************************************
     * Builds and returns the complete ReportsView page layout containing the
     * top KPI cards and the split history/corpus tables below.
     *
     * @return Root JavaFX Node for the Reports tab.
     **************************************************************************/
    public Node build() {
        updateDuplicateRateMetric();

        HBox kpiRow = buildKpiRow();
        VBox historyPanel = buildHistoryPanel();
        VBox importRecordPanel = buildImportedFilesPanel();

        // Allocate 65% width to the wider sentence log table and 35% to the file log
        SplitPane tablesSplit = new SplitPane(historyPanel, importRecordPanel);
        tablesSplit.setDividerPositions(0.65f);

        VBox contentContainer = new VBox(18, kpiRow, tablesSplit);
        VBox.setVgrow(tablesSplit, Priority.ALWAYS);

        registerStateListeners();
        loadReportData();

        return UIFactory.page(
                "The bigger picture.",
                "Corpus health, generation history, and patterns in your words.",
                contentContainer);
    }

    /**************************************************************************
     * Builds the horizontal row of four equal-width KPI summary cards at the
     * top of the dashboard.
     *
     * @return Configured HBox containing the four KPI panels.
     **************************************************************************/
    private HBox buildKpiRow() {
        HBox kpiRow = new HBox(15);
        String[] kpiTitles = {
                "Total Unique Vocabulary",
                "Total Bi-Gram Pairs",
                "Most Frequent Starting Word",
                "Overall Duplicate Rate"
        };
        Label[] kpiValues = {vocabularyLabel, bigramsLabel, topStarterLabel, duplicateRateLabel};

        for (int kpiIdx = 0; kpiIdx < kpiTitles.length; kpiIdx++) {
            VBox cardPanel = UIFactory.panel(kpiTitles[kpiIdx], kpiValues[kpiIdx]);
            HBox.setHgrow(cardPanel, Priority.ALWAYS);
            cardPanel.setMaxWidth(Double.MAX_VALUE);
            kpiRow.getChildren().add(cardPanel);
        }
        return kpiRow;
    }

    /**************************************************************************
     * Builds the left-hand Generated Sentence History panel with a live keyword
     * search field, duplicate-only filter checkbox, and styled audit table.
     *
     * @return Configured VBox panel for generated sentence logs.
     **************************************************************************/
    private VBox buildHistoryPanel() {
        TextField searchField = new TextField();
        searchField.setPromptText("Search generated sentences...");
        HBox.setHgrow(searchField, Priority.ALWAYS);

        CheckBox duplicatesOnlyCheck = new CheckBox("Filter: Show Duplicates Only");
        // Wrap sentenceHistory in a FilteredList to filter non-destructively without mutating logs
        FilteredList<LogItem> filteredHistory = new FilteredList<>(sentenceHistory);

        Runnable applyFilter = () -> filteredHistory.setPredicate(logItem ->
                logItem.sentence().toLowerCase().contains(searchField.getText().toLowerCase())
                        && (!duplicatesOnlyCheck.isSelected() || getOccurrenceCount(logItem.sentence()) > 1));

        searchField.textProperty().addListener((obs, oldText, newText) -> applyFilter.run());
        duplicatesOnlyCheck.setOnAction(actionEvent -> applyFilter.run());

        TableView<LogItem> historyTable = configureHistoryTable(filteredHistory);

        // Rebuild the frequency cache whenever history changes so status badges and KPIs stay synced
        sentenceHistory.addListener((ListChangeListener<LogItem>) change -> {
            sentenceCounts.clear();
            for (LogItem item : sentenceHistory) {
                sentenceCounts.merge(item.sentence(), 1L, Long::sum);
            }
            updateDuplicateRateMetric();
            applyFilter.run();
            historyTable.refresh();
        });

        VBox historyPanel = UIFactory.panel("Generated sentence history",
                new HBox(15, searchField, duplicatesOnlyCheck),
                historyTable);
        VBox.setVgrow(historyTable, Priority.ALWAYS);
        return historyPanel;
    }

    /**************************************************************************
     * Configures columns and custom duplicate/unique cell styling for the
     * generated sentence history TableView.
     *
     * @param filteredItems Filtered list backing the TableView rows.
     * @return Configured TableView of LogItem entries.
     **************************************************************************/
    private TableView<LogItem> configureHistoryTable(FilteredList<LogItem> filteredItems) {
        TableView<LogItem> historyTable = new TableView<>(filteredItems);
        UIFactory.column(historyTable, "Generated sentence", LogItem::sentence);
        UIFactory.column(historyTable, "Timestamp", LogItem::time);
        UIFactory.column(historyTable, "Algorithm", LogItem::algorithm);

        TableColumn<LogItem, String> statusColumn = UIFactory.column(historyTable, "Status",
                logItem -> getOccurrenceCount(logItem.sentence()) > 1
                        ? "Duplicate (Generated " + getOccurrenceCount(logItem.sentence()) + "x)"
                        : "Unique");

        // Apply green ("unique") or amber ("duplicate") CSS classes based on occurrence count
        statusColumn.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                getStyleClass().removeAll("unique", "duplicate");
                if (!empty && value != null) {
                    getStyleClass().add(value.startsWith("Unique") ? "unique" : "duplicate");
                }
            }
        });

        historyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        historyTable.getColumns().get(0).setPrefWidth(200);
        historyTable.setPrefHeight(230);
        return historyTable;
    }

    /**************************************************************************
     * Builds the right-hand Imported Corpus Files panel containing a manual
     * database refresh button and a table of ingested text files.
     *
     * @return Configured VBox panel for corpus import records.
     **************************************************************************/
    private VBox buildImportedFilesPanel() {
        TableView<CorpusItem> filesTable = new TableView<>(importedFiles);
        UIFactory.column(filesTable, "Imported Corpus", CorpusItem::file);
        UIFactory.column(filesTable, "Word Count", CorpusItem::count);
        UIFactory.column(filesTable, "Timestamp", CorpusItem::time);

        filesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        filesTable.setPrefHeight(140);
        filesTable.getColumns().get(1).setPrefWidth(50);
        filesTable.getColumns().get(2).setPrefWidth(100);

        Button refreshBtn = UIFactory.button("Refresh from DB", "", this::loadReportData);

        VBox importRecordPanel = UIFactory.panel("Imported corpus files", refreshBtn, filesTable);
        VBox.setVgrow(filesTable, Priority.ALWAYS);
        return importRecordPanel;
    }

    /**************************************************************************
     * Registers listeners on shared AppState collections and version flags so
     * the report automatically refreshes after imports or sentence generation.
     **************************************************************************/
    private void registerStateListeners() {
        state.getWords().addListener((ListChangeListener<WordItem>) change -> loadReportData());
        state.getCorpora().addListener((ListChangeListener<CorpusItem>) change -> loadReportData());
        // Trigger a reload when EditorView signals new DB writes via dataVersionProperty
        state.dataVersionProperty().addListener((obs, oldVer, newVer) -> loadReportData());

        // In offline mode, mirror in-memory session history directly since DB queries are unavailable
        state.getHistory().addListener((ListChangeListener<LogItem>) change -> {
            updateDuplicateRateMetric();
            if (!state.isDatabaseConnected()) {
                sentenceHistory.setAll(state.getHistory());
            }
        });
    }

    /**************************************************************************
     * Populates KPI cards, imported corpus records, and sentence history from
     * MySQL when connected, or computes equivalent metrics from in-memory
     * AppState collections when running offline.
     **************************************************************************/
    private void loadReportData() {
        if (state.isDatabaseConnected()) {
            state.setStatus("Loading report from the DB...");
            dbRunner.rundb(DatabaseManager::getCorpusStats, stats -> {
                vocabularyLabel.setText(String.valueOf(stats.words()));
                bigramsLabel.setText(String.valueOf(stats.transitions()));
                topStarterLabel.setText(stats.topStartWord() == null ? "N/A" : stats.topStartWord());
            }, "Could not load the stats: ");

            dbRunner.rundb(DatabaseManager::getImportedFiles, rows ->
                            importedFiles.setAll(rows.stream()
                                    .map(row -> new CorpusItem(
                                            row.filename(),
                                            String.valueOf(row.wordCount()),
                                            row.importDate().format(TIME_FORMAT)))
                                    .toList()),
                    "Could not load imported files table: ");

            dbRunner.rundb(DatabaseManager::getGeneratedSentences, rows ->
                            sentenceHistory.setAll(rows.stream()
                                    .map(row -> new LogItem(
                                            row.sentence(),
                                            row.generatedAt().format(TIME_FORMAT),
                                            row.algorithm()))
                                    .toList()),
                    "Could not load generated sentences: ");
        } else {
            vocabularyLabel.setText(String.valueOf(state.getWords().size()));
            bigramsLabel.setText(String.valueOf(
                    state.getTransitions().values().stream().mapToInt(Map::size).sum()));
            topStarterLabel.setText(state.getWords().stream()
                    .max(Comparator.comparingInt(WordItem::starts))
                    .map(WordItem::text)
                    .orElse("N/A"));
            importedFiles.setAll(state.getCorpora());
            sentenceHistory.setAll(state.getHistory());
        }
    }

    /**************************************************************************
     * Recomputes the percentage of non-unique entries in sentenceHistory and
     * updates the Overall Duplicate Rate KPI label.
     **************************************************************************/
    private void updateDuplicateRateMetric() {
        long uniqueCount = sentenceHistory.stream().map(LogItem::sentence).distinct().count();
        int totalCount = sentenceHistory.size();
        double ratePct = (totalCount == 0) ? 0.0 : 100.0 * (totalCount - uniqueCount) / totalCount;
        duplicateRateLabel.setText(String.format("%.1f%%", ratePct));
    }

    /**************************************************************************
     * Returns how many times a given sentence appears in the loaded history.
     *
     * @param sentence Sentence text to look up.
     * @return Occurrence count, or 0 if not present.
     **************************************************************************/
    private long getOccurrenceCount(String sentence) {
        return sentenceCounts.getOrDefault(sentence, 0L);
    }
}