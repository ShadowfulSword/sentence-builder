/******************************************************************************
 * Sentence Builder - Vocabulary and Database Explorer View (VocabularyView)
 *
 * This module implements the vocabulary inspection and management tab for the
 * Sentence Builder desktop application. It splits the workspace into two
 * synchronized panes:
 * 1. Left Panel (Vocabulary Explorer): A searchable, frequency-filtered, and
 *    sortable table displaying every corpus word alongside its total
 *    frequency, sentence-start count, sentence-end count, and unique follower
 *    count.
 * 2. Right Panel (Word Details & Local Editor): An inspector showing all
 *    following words and transition probabilities for the selected word,
 *    paired with editable frequency fields and Save/Delete actions that sync
 *    with MySQL (or the in-memory model when offline).
 *
 * Written by Oudom Pach (OTP220001) and Ayush Kafley (axk220167) for
 * CS 4485.0W1 (Senior Design Project) at The University of Texas at Dallas,
 * starting October 20, 2026.
 * Oudom Pach OTP220001 10/20/2026 Initial Creation: Vocabulary and database explorer tab
 * Ayush Kafley axk220167 11/05/2026 Revised: Connected VocabularyView to DatabaseManager via DbRunner
 * Oudom Pach OTP220001 11/10/2026 Revised: Removed redundant local word deletion in DB mode
 * Gabriel Goble GGG220000 11/12/2026 Revised: Made UI changes to improve overall usability, mainly spacing changes.
 * Gabriel Goble GGG220000 11/28/2026 Revised: Utilizing an AI tool (Gemini) code was refactored into smaller
 *                                             routines for better readability and to ensure compliance with
 *                                             documentation standards. Prompt: Could you help refactor this code
 *                                             to 1. make it compliant with documentation standards and 2. breakdown
 *                                             the program into smaller routines for readability?
 ******************************************************************************/
package frontend.views;

import backend.Database.DatabaseManager;
import backend.Database.FollowerRow;
import frontend.DbRunner;
import frontend.UIFactory;
import frontend.state.AppState;
import frontend.state.AppState.TransitionItem;
import frontend.state.AppState.WordItem;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class VocabularyView {
    private final AppState state;
    private final DbRunner dbRunner; // Executes DB queries off the JavaFX UI thread to prevent freezes
    private final ObservableList<WordItem> words = FXCollections.observableArrayList();

    // Shared UI controls accessed across explorer and inspector routines
    private final ComboBox<String> sortComboBox = new ComboBox<>(FXCollections.observableArrayList(
            "Alphabetical (A–Z)", "Total Frequency", "Start Count", "End Count"));
    private TableView<WordItem> vocabularyTable;
    private TableView<TransitionItem> transitionsTable;
    private Label selectedWordLabel;
    private TextField totalCountField;
    private TextField startCountField;
    private TextField endCountField;

    /**************************************************************************
     * Constructs the VocabularyView with shared application state and
     * initializes the asynchronous database runner.
     *
     * @param state Shared application state holding corpus words and transitions.
     **************************************************************************/
    public VocabularyView(AppState state) {
        this.state = state;
        this.dbRunner = new DbRunner(state);
    }

    /**************************************************************************
     * Builds and returns the complete VocabularyView page layout containing
     * the explorer table on the left and the word inspector on the right.
     *
     * @return Root JavaFX Node for the Vocabulary tab.
     **************************************************************************/
    public Node build() {
        VBox explorerPanel = buildExplorerPanel();
        VBox inspectorPanel = buildInspectorPanel();

        // Reload vocabulary automatically whenever new corpora are imported
        state.getWords().addListener((ListChangeListener<WordItem>) change -> loadVocabulary());

        // Allocate 65% width to the main table and 35% to the detail editor
        SplitPane splitPane = new SplitPane(explorerPanel, inspectorPanel);
        splitPane.setDividerPositions(0.65);

        loadVocabulary();

        return UIFactory.page(
                "Every word has a story.",
                "Explore your corpus and inspect the connections between words.",
                splitPane);
    }

    /**************************************************************************
     * Builds the left-hand Vocabulary Explorer panel containing the prefix
     * filter field, minimum frequency spinner, sort selector, and word table.
     *
     * @return Configured VBox panel for browsing corpus words.
     **************************************************************************/
    private VBox buildExplorerPanel() {
        TextField prefixSearchField = new TextField();
        prefixSearchField.setPromptText("Filter by word prefix...");
        prefixSearchField.getStyleClass().add("composition");
        HBox.setHgrow(prefixSearchField, Priority.ALWAYS);

        Spinner<Integer> minFrequencySpinner = new Spinner<>(0, 1000000, 1);
        minFrequencySpinner.setPrefWidth(100);

        // Wrap words in a FilteredList so search/frequency filters hide rows non-destructively
        FilteredList<WordItem> filteredWords = new FilteredList<>(words);
        Runnable applyFilter = () -> filteredWords.setPredicate(wordItem ->
                wordItem.text().startsWith(prefixSearchField.getText().toLowerCase())
                        && wordItem.total() >= minFrequencySpinner.getValue());

        prefixSearchField.textProperty().addListener((obs, oldText, newText) -> applyFilter.run());
        minFrequencySpinner.valueProperty().addListener((obs, oldVal, newVal) -> applyFilter.run());
        applyFilter.run();

        vocabularyTable = configureVocabularyTable(filteredWords);

        sortComboBox.getSelectionModel().select("Total Frequency");
        sortComboBox.setOnAction(actionEvent -> applyVocabularySort());

        HBox filterBar = new HBox(10,
                prefixSearchField,
                new Label("Min Frequency ≥"), minFrequencySpinner,
                new Label("Sort:"), sortComboBox);

        VBox explorerPanel = UIFactory.panel("Vocabulary explorer", filterBar, vocabularyTable);
        VBox.setVgrow(vocabularyTable, Priority.ALWAYS);
        return explorerPanel;
    }

    /**************************************************************************
     * Configures the columns and resize policy for the primary vocabulary
     * TableView.
     *
     * @param filteredWords Filtered list backing the TableView rows.
     * @return Configured TableView of WordItem entries.
     **************************************************************************/
    private TableView<WordItem> configureVocabularyTable(FilteredList<WordItem> filteredWords) {
        TableView<WordItem> table = new TableView<>(filteredWords);
        UIFactory.column(table, "Word", WordItem::text);
        UIFactory.column(table, "Total Frequency", wordItem -> "" + wordItem.total());
        UIFactory.column(table, "Sentence Start Count", wordItem -> "" + wordItem.starts());
        UIFactory.column(table, "Sentence End Count", wordItem -> "" + wordItem.ends());
        UIFactory.column(table, "Unique Follow Words", wordItem -> "" + wordItem.follows());
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        return table;
    }

    /**************************************************************************
     * Sorts the underlying vocabulary list in place according to the metric
     * currently selected in sortComboBox.
     **************************************************************************/
    private void applyVocabularySort() {
        Comparator<WordItem> comparator = switch (sortComboBox.getSelectionModel().getSelectedIndex()) {
            case 0 -> Comparator.comparing(WordItem::text);
            case 2 -> Comparator.comparingInt(WordItem::starts).reversed();
            case 3 -> Comparator.comparingInt(WordItem::ends).reversed();
            default -> Comparator.comparingInt(WordItem::total).reversed();
        };
        FXCollections.sort(words, comparator);
    }

    /**************************************************************************
     * Loads vocabulary entries and statistics from MySQL on a background
     * thread when connected, or falls back to in-memory AppState data offline.
     **************************************************************************/
    private void loadVocabulary() {
        if (state.isDatabaseConnected()) {
            state.setStatus("Loading vocab from MySQL Database...");
            dbRunner.rundb(DatabaseManager::getAllWords, rows -> {
                words.setAll(rows.stream()
                        .map(row -> new WordItem(row.word(), row.total(), row.start(), row.end(), row.follows()))
                        .toList());
                state.setStatus("Loaded " + rows.size() + " words from the Database");
                // Re-apply the active dropdown sort order after replacing table contents
                applyVocabularySort();
            }, "Could not connect to Database: ");
        } else {
            words.setAll(state.getWords());
            applyVocabularySort();
        }
    }

    /**************************************************************************
     * Builds the right-hand Word Details inspector panel with editable count
     * fields, a follower probability table, and Save/Delete action buttons.
     *
     * @return Configured VBox panel for editing the selected word.
     **************************************************************************/
    private VBox buildInspectorPanel() {
        selectedWordLabel = UIFactory.label("Select a word", "title");

        totalCountField = new TextField();
        HBox.setHgrow(totalCountField, Priority.ALWAYS);
        startCountField = new TextField();
        HBox.setHgrow(startCountField, Priority.ALWAYS);
        endCountField = new TextField();
        HBox.setHgrow(endCountField, Priority.ALWAYS);

        transitionsTable = configureTransitionsTable();

        vocabularyTable.getSelectionModel().selectedItemProperty().addListener(
                (obs, oldWord, selectedWord) -> handleWordSelection(selectedWord));

        Button saveBtn = UIFactory.button("Save Changes to Database", "primary", this::saveWordChanges);
        Button deleteBtn = UIFactory.button("Delete Word from DB", "danger", this::deleteSelectedWord);

        VBox labelsColumn = new VBox(10,
                new Label("Total Count:"), UIFactory.spacer(),
                new Label("Start Count:"), UIFactory.spacer(),
                new Label("End Count:"), UIFactory.spacer());
        VBox fieldsColumn = new VBox(10, totalCountField, startCountField, endCountField);

        return UIFactory.panel("Word details · local editor",
                selectedWordLabel,
                new HBox(10, labelsColumn, fieldsColumn),
                new Label("Follow-word transitions"),
                transitionsTable,
                new HBox(10, saveBtn, UIFactory.spacer(), deleteBtn));
    }

    /**************************************************************************
     * Configures the secondary TableView displaying words that follow the
     * selected word along with their pair counts and transition probabilities.
     *
     * @return Configured TableView of TransitionItem entries.
     **************************************************************************/
    private TableView<TransitionItem> configureTransitionsTable() {
        TableView<TransitionItem> table = new TableView<>();
        UIFactory.column(table, "Following Word", TransitionItem::word);
        UIFactory.column(table, "Pair Count", transition -> "" + transition.count());
        UIFactory.column(table, "Transition Probability %", TransitionItem::probability);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_ALL_COLUMNS);
        table.setPrefHeight(230);
        return table;
    }

    /**************************************************************************
     * Populates the inspector text fields and follower transition table when a
     * row is selected in the vocabulary table, or clears them on deselection.
     *
     * @param selectedWord Newly selected WordItem, or null if selection cleared.
     **************************************************************************/
    private void handleWordSelection(WordItem selectedWord) {
        if (selectedWord == null) {
            clearInspectorFields();
            return;
        }

        selectedWordLabel.setText("Editing: " + selectedWord.text());
        totalCountField.setText("" + selectedWord.total());
        startCountField.setText("" + selectedWord.starts());
        endCountField.setText("" + selectedWord.ends());

        String targetWord = selectedWord.text();
        transitionsTable.getItems().clear();

        if (state.isDatabaseConnected()) {
            dbRunner.rundb(db -> db.getFollowers(targetWord), followers -> {
                // Discard stale query results if the user clicked another word while DB was loading
                WordItem currentSelection = vocabularyTable.getSelectionModel().getSelectedItem();
                if (currentSelection != null && currentSelection.text().equals(targetWord)) {
                    showFollowers(transitionsTable, followers);
                }
            }, "Could not load follow words: ");
        } else {
            populateOfflineFollowers(targetWord);
        }
    }

    /**************************************************************************
     * Resets all inspector labels, input fields, and transition rows so stale
     * word details are not displayed when no row is selected.
     **************************************************************************/
    private void clearInspectorFields() {
        selectedWordLabel.setText("Select a word");
        totalCountField.clear();
        startCountField.clear();
        endCountField.clear();
        transitionsTable.getItems().clear();
    }

    /**************************************************************************
     * Computes transition probabilities from the in-memory transitions map
     * when running without a live database connection.
     *
     * @param targetWord Word whose following transitions should be displayed.
     **************************************************************************/
    private void populateOfflineFollowers(String targetWord) {
        Map<String, Integer> nextWords = state.getTransitions().get(targetWord);
        if (nextWords == null) {
            return;
        }
        int totalFollows = nextWords.values().stream().mapToInt(Integer::intValue).sum();
        nextWords.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .forEach(entry -> transitionsTable.getItems().add(new TransitionItem(
                        entry.getKey(),
                        entry.getValue(),
                        String.format("%.1f%%", 100.0 * entry.getValue() / Math.max(1, totalFollows)))));
    }

    /**************************************************************************
     * Validates user-edited frequency counts and persists them to MySQL when
     * connected, or updates the in-memory word lists when offline.
     **************************************************************************/
    private void saveWordChanges() {
        WordItem selectedWord = vocabularyTable.getSelectionModel().getSelectedItem();
        if (selectedWord == null) {
            return;
        }

        try {
            int newTotal = Integer.parseInt(totalCountField.getText());
            int newStarts = Integer.parseInt(startCountField.getText());
            int newEnds = Integer.parseInt(endCountField.getText());

            // Enforce domain invariant: start/end occurrences are subsets of total occurrences
            if (newTotal < 0 || newStarts < 0 || newEnds < 0 || newStarts > newTotal || newEnds > newTotal) {
                throw new IllegalArgumentException();
            }

            if (state.isDatabaseConnected()) {
                saveCount(selectedWord, newTotal, newStarts, newEnds);
            } else {
                updateLocalWordItem(selectedWord, newTotal, newStarts, newEnds);
                state.setStatus("Word counts saved in memory; no database connected");
            }
        } catch (IllegalArgumentException invalidEx) {
            state.setStatus("Enter nonnegative counts; start and end counts cannot exceed total.");
        }
    }

    /**************************************************************************
     * Prompts for confirmation and deletes the selected word from MySQL (or
     * removes the word and its transitions from in-memory state when offline).
     **************************************************************************/
    private void deleteSelectedWord() {
        WordItem selectedWord = vocabularyTable.getSelectionModel().getSelectedItem();
        if (selectedWord == null) {
            return;
        }

        String targetLocation = state.isDatabaseConnected() ? "the Database?" : "the local model?";
        Alert confirmDialog = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete \"" + selectedWord.text() + "\" from " + targetLocation,
                ButtonType.CANCEL, ButtonType.OK);

        if (confirmDialog.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
            return;
        }

        if (state.isDatabaseConnected()) {
            dbRunner.rundb(db -> db.removeWord(selectedWord.text()), removed -> {
                clearInspectorFields();
                state.setStatus(removed
                        ? "Deleted \"" + selectedWord.text() + "\" from the Database"
                        : "\"" + selectedWord.text() + "\" was already gone");
                loadVocabulary();
            }, "Couldn't delete from Database: ");
        } else {
            clearInspectorFields();
            words.remove(selectedWord);
            state.getWords().remove(selectedWord);
            // Purge both outgoing transitions from this word and incoming transitions pointing to it
            state.getTransitions().remove(selectedWord.text());
            state.getTransitions().values().forEach(transitionMap -> transitionMap.remove(selectedWord.text()));
            state.setStatus("Word deleted from in-memory model");
        }
    }

    /**************************************************************************
     * Replaces a WordItem in both the local view list and shared AppState
     * after a frequency edit succeeds.
     *
     * @param original Original WordItem prior to editing.
     * @param newTotal Updated total frequency count.
     * @param newStart Updated sentence-start count.
     * @param newEnd   Updated sentence-end count.
     **************************************************************************/
    private void updateLocalWordItem(WordItem original, int newTotal, int newStart, int newEnd) {
        WordItem updated = new WordItem(original.text(), newTotal, newStart, newEnd, original.follows());
        int localIdx = words.indexOf(original);
        if (localIdx >= 0) {
            words.set(localIdx, updated);
        }
        int stateIdx = state.getWords().indexOf(original);
        if (stateIdx >= 0) {
            state.getWords().set(stateIdx, updated);
        }
    }

    /**************************************************************************
     * Populates the follower transitions table and computes each follower's
     * relative transition percentage from raw database follow counts.
     *
     * @param pairs     Target TableView displaying follower transitions.
     * @param followers List of FollowerRow records returned from MySQL.
     **************************************************************************/
    private void showFollowers(TableView<TransitionItem> pairs, List<FollowerRow> followers) {
        int totalFollows = followers.stream().mapToInt(FollowerRow::follows).sum();
        for (FollowerRow follower : followers) {
            double pct = 100.0 * follower.follows() / Math.max(1, totalFollows);
            pairs.getItems().add(new TransitionItem(
                    follower.word(),
                    follower.follows(),
                    String.format("%.1f%%", pct)));
        }
    }

    /**************************************************************************
     * Persists updated word frequency counts to MySQL asynchronously and
     * refreshes the UI table rows once the database confirms the update.
     *
     * @param word  Target WordItem being modified.
     * @param total New total occurrence count.
     * @param start New sentence-start occurrence count.
     * @param end   New sentence-end occurrence count.
     **************************************************************************/
    private void saveCount(WordItem word, int total, int start, int end) {
        dbRunner.rundb(db -> db.updateWordFrequencies(word.text(), total, start, end), saved -> {
            if (!saved) {
                state.setStatus("\"" + word.text() + "\" is no longer in the database. Please reload and try again");
                return;
            }
            updateLocalWordItem(word, total, start, end);
            state.setStatus("Saved changes of \"" + word.text() + "\" to the Database");
        }, "Couldn't save to the Database: ");
    }
}