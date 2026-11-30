
// Oudom Pach OTP220001 10/20/2026 Initial Creation: Composition text editor and sentence generator tab
// Ayush Kafley axk220167 11/05/2026 Revised: Integrated DbRunner for database-driven random word selection
// Andrew Park AXP220253 11/16/2026 Revised: Implemented spinner UI for temperature algo driven sentence gen
// Oudom Pach OTP220001 11/19/26 Revised: Bug fix to remove trailing space when inserting suggested word

/******************************************************************************
 * Sentence Builder - Composition Editor and Generator View (EditorView)
 *
 * This module implements the primary workspace tab for the Sentence Builder
 * desktop application. It divides the screen into two interactive panels:
 * 1. Left Panel (Composition Editor): A multi-line text area supporting
 *    real-time next-word autocomplete triggered on spacebar presses (via
 *    weighted probability or temperature scaling), TAB-key acceptance of the
 *    top suggestion, live word/character counting, and automatic background
 *    corpus ingestion whenever the user completes a sentence with terminal
 *    punctuation (., !, ?).
 * 2. Right Panel (Sentence Generator): Controls to pick or randomize a
 *    starting word, choose a generation algorithm and temperature, specify a
 *    batch size, optionally self-ingest generated output back into the corpus,
 *    and selectively append generated sentence cards into the editor.
 *
 * Written by Oudom Pach (OTP220001), Ayush Kafley (axk220167),
 * Andrew Park (AXP220253), and Gabriel Goble (GGG220000) for CS 4485.0W1
 * (Senior Design Project) at The University of Texas at Dallas, starting October 20, 2026.
 *
 * Oudom Pach OTP220001 10/20/2026 Initial Creation: Composition text editor and sentence generator tab
 * Ayush Kafley axk220167 11/05/2026 Revised: Integrated DbRunner for database-driven random word selection
 * Andrew Park AXP220253 11/16/2026 Revised: Implemented spinner UI for temperature algo driven sentence gen
 * Oudom Pach OTP220001 11/19/26 Revised: Bug fix to remove trailing space when inserting suggested word
 * Gabriel Goble GGG220000 11/28/26 Revised: Utilizing an AI tool (Gemini) code was refactored into smaller
 *                                           routines for better readability and to ensure compliance with
 *                                           documentation standards. Prompt: Could you help refactor this code
 *                                           to 1. make it compliant with documentation standards and 2. breakdown
 *                                           the program into smaller routines for readability?
 ******************************************************************************/
package frontend.views;

import backend.Database.DatabaseManager;
import backend.Database.TransitionData;
import backend.Ingestion.CorpusRepository;
import backend.Ingestion.GutenbergIngestor;
import backend.Ingestion.TextSanitizer;
import frontend.DbRunner;
import frontend.UIFactory;
import frontend.state.AppState;
import frontend.state.AppState.LogItem;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Spinner;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

public class EditorView {
    private final AppState state;
    private final TextArea editor = new TextArea();
    private final Random random = new Random();
    //true while a menu choice is being written, so that edit does not open another menu
    private boolean applyingSuggestion;
    //runner object to call all DB transactions on a background thread to not freeze the app
    private final DbRunner dbRunner; // Runs DB queries off the JavaFX UI thread to prevent freezes

    // Shared UI controls accessed across helper routines
    private final ComboBox<String> algorithmBox = new ComboBox<>(
            FXCollections.observableArrayList("Weighted Probabilistic", "Temperature"));
    private final ContextMenu suggestionsMenu = new ContextMenu();
    private String topSuggestedWord = null; // Stores rank-1 prediction for instant TAB completion
    private int ingestedUpToIndex = 0;      // Tracks character offset already ingested into corpus

    /**************************************************************************
     * Constructs the EditorView with shared application state and initializes
     * the asynchronous database runner.
     *
     * @param state Shared application state holding corpus data and DB status.
     **************************************************************************/
    public EditorView(AppState state) {
        this.state = state;
        this.dbRunner = new DbRunner(state);
    }

    /**************************************************************************
     * Builds and returns the complete EditorView page layout containing the
     * composition editor on the left and the sentence generator on the right.
     *
     * @return Root JavaFX Node for the Editor tab.
     **************************************************************************/
    public Node build() {
        //set the default algorithm selected in the algorithm dropdown to
        //the first option (Weighted Probabilistic)
        algorithmBox.getSelectionModel().selectFirst();
        algorithmBox.setMaxWidth(Double.MAX_VALUE);

        VBox leftPanel = buildCompositionPanel();
        VBox rightPanel = buildGeneratorPanel();

        // Allocate 55% width to the writing area and 45% to generation controls
        // to avoid truncation of text elements
        SplitPane splitPane = new SplitPane(leftPanel, rightPanel);
        splitPane.setDividerPositions(0.55);

        return UIFactory.page(
                "From a single word to something more.",
                "Write naturally, explore what comes next, or let probability lead the way.",
                splitPane);
    }

/**************************************************************************
 * Configures the left-hand composition editor panel, attaching predictive
 * word autocomplete, automatic sentence ingestion, and live counters.
 *
 * @return Configured VBox panel containing the text editor and status labels.
 **************************************************************************/
private VBox buildCompositionPanel() {
    editor.setWrapText(true);
    editor.getStyleClass().add("composition");
    editor.setPrefHeight(340);
    editor.setPromptText("Type your composition here, or generate and add sentences from the right panel...");

    setupAutocomplete();
    setupLiveSentenceIngestion();

    Label counterLabel = UIFactory.label("0 words · 0 characters", "helper-text");
    editor.textProperty().addListener((obs, oldText, newText) ->
            counterLabel.setText(formatWordAndCharCount(newText)));

    Label suggestionHint = UIFactory.label(
            state.isDatabaseConnected()
                    ? "Live probabilistic suggestions powered by MySQL corpus."
                    : "Demo suggestions · Connect database or import corpus to train.",
            "helper-text");

    VBox leftPanel = UIFactory.panel("Composition",
            editor,
            UIFactory.label("Click/Tab to choose a suggested word, or keep typing to ignore.", "helper-text"),
            suggestionHint,
            counterLabel,
            UIFactory.button("Clear text", "", editor::clear));
    VBox.setVgrow(editor, Priority.ALWAYS);
    return leftPanel;
}

// Oudom Pach OTP220001 11/3/2026 Revised: Added dynamic predictive suggestions and TAB auto-complete
// Holds the top suggested word so typing TAB automatically chooses it
/**************************************************************************
 * Attaches key and text listeners. A space opens the next-word percentage
 * menu. Any other edit opens prefix completions for the word being typed.
 **************************************************************************/
private void setupAutocomplete() {
    suggestionsMenu.setOnShown(e -> Platform.runLater(editor::requestFocus));
    suggestionsMenu.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
        if (e.getCode() == KeyCode.ESCAPE) {
            suggestionsMenu.hide();
            e.consume();
        } else if (e.getCode() == KeyCode.TAB) {
            e.consume();
            String pick = topSuggestedWord;
            suggestionsMenu.hide();
            if (pick != null)
                acceptSuggestion(pick);
        } else if (e.getCode() == KeyCode.SPACE) {
            editor.insertText(editor.getCaretPosition(), " ");
            e.consume();
        }
    });
    suggestionsMenu.addEventFilter(KeyEvent.KEY_TYPED, e -> {
        String ch = e.getCharacter();
        if (ch == null || ch.isEmpty() || ch.charAt(0) == ' ' || Character.isISOControl(ch.charAt(0))) {
            e.consume();
            return;
        }
        editor.insertText(editor.getCaretPosition(), ch);
        e.consume();
    });

    editor.textProperty().addListener((obs, oldText, newText) -> {
        topSuggestedWord = null;
        if (applyingSuggestion) {
            suggestionsMenu.hide();
            return;
        }
        if (newText == null || (!editor.isFocused() && !suggestionsMenu.isShowing())) {
            suggestionsMenu.hide();
            return;
        }

        String before = oldText == null ? "" : oldText;
        int start = 0;
        int oldEnd = before.length();
        int newEnd = newText.length();
        int shared = Math.min(oldEnd, newEnd);
        while (start < shared && before.charAt(start) == newText.charAt(start))
            start++;
        while (oldEnd > start && newEnd > start
                && before.charAt(oldEnd - 1) == newText.charAt(newEnd - 1)) {
            oldEnd--;
            newEnd--;
        }
        String inserted = newText.substring(start, newEnd);

        if (!inserted.isEmpty() && Character.isWhitespace(inserted.charAt(inserted.length() - 1))) {
            int wordEnd = newEnd;
            while (wordEnd > start && Character.isWhitespace(newText.charAt(wordEnd - 1)))
                wordEnd--;
            //Ayush kafley axk220167 11/12/2026 updated so the lastword uses TextSanitizer's sanitize
            String lastWord = TextSanitizer.sanitize(wordEndingAt(newText, wordEnd));
            if (lastWord.isEmpty()) {
                suggestionsMenu.hide();
                return;
            }
            boolean useTemperature = "Temperature".equals(algorithmBox.getValue());
            ArrayList<TransitionData> transitions = state.getTransitions(useTemperature, lastWord);
            if (transitions == null || transitions.isEmpty())
                suggestionsMenu.hide();
            else
                populateSuggestionsMenu(transitions);
            return;
        }

        int[] bounds = tokenBounds(newText, newEnd);
        String prefix = TextSanitizer.sanitize(newText.substring(bounds[0], bounds[1]));
        if (prefix.isEmpty() || prefix.indexOf(' ') >= 0) {
            suggestionsMenu.hide();
            return;
        }
        showChoices(localCompletions(previousWord(newText, bounds[0]), prefix));
    });

    // Oudom Pach OTP220001 11/19/26 Bug fix: Removed extra trailing space on TAB auto-complete
    // Listens for TAB when suggestions are open to accept the top word; ESC dismisses
    editor.setOnKeyPressed(keyEvent -> {
        if (keyEvent.getCode() == KeyCode.TAB && suggestionsMenu.isShowing() && topSuggestedWord != null) {
            keyEvent.consume();
            suggestionsMenu.hide();
            acceptSuggestion(topSuggestedWord);
        } else if (keyEvent.getCode() == KeyCode.ESCAPE) {
            suggestionsMenu.hide();
        }
    });
}

    /**************************************************************************
               * Extracts and sanitizes the word immediately preceding the editor caret
               * so punctuation or casing differences do not miss database transitions.
               *
               * @param fullText Current text inside the composition editor.
               * @return Sanitized preceding word, or empty string if none exists.
               **************************************************************************/
              private String extractSanitizedWordBeforeCaret(String fullText) {
                  int caretPos = editor.getCaretPosition();
                  String textBeforeCaret = fullText.substring(0, Math.min(caretPos, fullText.length())).trim();
                  if (textBeforeCaret.isEmpty()) {
                      return "";
                  }
                  int lastSpaceIdx = textBeforeCaret.lastIndexOf(' ');
                  String rawWord = (lastSpaceIdx == -1)
                          ? textBeforeCaret
                          : textBeforeCaret.substring(lastSpaceIdx + 1);
                  return TextSanitizer.sanitize(rawWord);
              }

              /**************************************************************************
               * Populates and displays the context menu with up to five predicted next
               * words and their relative probability percentages.
               *
               * @param transitions Ranked list of candidate next-word transitions.
               **************************************************************************/
              private void populateSuggestionsMenu(ArrayList<TransitionData> transitions) {
                  if (transitions == null || transitions.isEmpty()) {
                      return;
                  }

                  suggestionsMenu.getItems().clear();
                  long totalFrequency = 0;
                  for (TransitionData transition : transitions) {
                      totalFrequency += transition.getFrequency();
                  }

                  topSuggestedWord = transitions.getFirst().getNextWord();
                  int maxChoices = Math.min(5, transitions.size());

                  for (int choiceIdx = 0; choiceIdx < maxChoices; choiceIdx++) {
                      TransitionData entry = transitions.get(choiceIdx);
                      String candidateWord = entry.getNextWord();
                      double probabilityPct = (entry.getFrequency() * 100.0) / Math.max(1, totalFrequency);

                      MenuItem item = new MenuItem(
                              String.format("%d.  %-15s (%4.1f%%)", choiceIdx + 1, candidateWord, probabilityPct));
                      // Oudom Pach OTP220001 11/19/26 Bug fix: Removed extra trailing space after inserted suggested word
                      item.setOnAction(actionEvent -> {
                          editor.insertText(editor.getCaretPosition(), candidateWord);
                          suggestionsMenu.hide();
                      });
                      suggestionsMenu.getItems().add(item);
                  }

                  suggestionsMenu.show(editor, Side.BOTTOM, 20, -120);
              }

            //written by Ayush Kafley (axk220167)
            //ingest a full sentence once the user finishes it with (./!/?)
            /**************************************************************************
             * Monitors user typing in the editor and automatically ingests completed
             * sentences into the corpus when terminal punctuation (., !, ?) is typed.
             **************************************************************************/
            private void setupLiveSentenceIngestion() {
                editor.textProperty().addListener((obs, oldText, newText) -> {
                    if (newText == null) {
                        ingestedUpToIndex = 0;
                        return;
                    } 

            // Skip ingestion when text is inserted programmatically (e.g., "Add to Text" buttons)
            // because generated sentences are already handled by the batch self-ingest toggle.
            // A suggestion menu can hold focus while the user is still typing.
             if (!editor.isFocused() && !suggestionsMenu.isShowing()) {
                ingestedUpToIndex = newText.length();
                return;
            }

            // Clamp watermark if the user deleted previously ingested text
            if (newText.length() < ingestedUpToIndex) {
                ingestedUpToIndex = newText.length();
            }

            // Process only single-character user keystrokes to avoid partial paste mismatches
            if (oldText == null || newText.length() != oldText.length() + 1) {
                return;
            }

            int insertedIndex = findFirstDifferenceIndex(oldText, newText);

            // If the user edited earlier text, shift the watermark forward rather than re-ingesting
            if (insertedIndex < ingestedUpToIndex) {
                ingestedUpToIndex++;
                return;
            }

            char typedChar = newText.charAt(insertedIndex);
            if (typedChar == '.' || typedChar == '!' || typedChar == '?') {
                // Avoid splitting sentences prematurely on abbreviations like "Mr." or "Dr."
                if (typedChar == '.' && endsWithAbbreviation(newText, insertedIndex)) {
                    return;
                }
                String completedSentence = newText.substring(ingestedUpToIndex, insertedIndex + 1);
                ingestedUpToIndex = insertedIndex + 1;
                if (!completedSentence.isBlank()) {
                    selfIngest(List.of(completedSentence));
                }
            }
        });
    }

    /**************************************************************************
     * Finds the index where a newly typed character was inserted by comparing
     * the previous and updated strings from left to right.
     *
     * @param oldText Text prior to the edit.
     * @param newText Text after a single character insertion.
     * @return Index of the newly inserted character.
     **************************************************************************/
    private int findFirstDifferenceIndex(String oldText, String newText) {
        int charIndex = 0;
        while (charIndex < oldText.length() && oldText.charAt(charIndex) == newText.charAt(charIndex)) {
            charIndex++;
        }
        return charIndex;
    }

    /**************************************************************************
     * Formats the live word and character count readout for the editor footer.
     *
     * @param text Current editor content.
     * @return Formatted string such as "12 words · 68 characters".
     **************************************************************************/
    private String formatWordAndCharCount(String text) {
        int wordCount = (text == null || text.isBlank()) ? 0 : text.trim().split("\\s+").length;
        int charCount = (text == null) ? 0 : text.length();
        return wordCount + " words · " + charCount + " characters";
    }

    /**************************************************************************
     * Builds the right-hand sentence generator panel, including starting word
     * selection, algorithm/temperature/batch controls, and generated cards.
     *
     * @return Configured VBox panel for sentence generation.
     **************************************************************************/
    private VBox buildGeneratorPanel() {
        TextField startingField = new TextField(resolveInitialStartingWord());
        startingField.setPromptText("Starting word");
        CheckBox randomStartingWordsCheck = new CheckBox("Randomize starting words");
        HBox startRow = buildStartingWordRow(startingField, randomStartingWordsCheck);

        Spinner<Double> tempSpinner = createTemperatureSpinner();
        Spinner<Integer> countSpinner = createBatchCountSpinner();
        CheckBox selfIngestCheck = new CheckBox("Self-Ingest generated sentences into DB");

        VBox batchContainer = new VBox(9);
        List<CheckBox> cardCheckboxes = new ArrayList<>();
        List<String> generatedSentences = new ArrayList<>();

        //Oudom Pach OTP220001 11/12/2026 Added:
        // If the database is connected and has words, generate an initial batch using real Markov probabilities
        // Pre-populate an initial batch if corpus words are already loaded in memory
        if (!state.getWords().isEmpty()) {
            for (int seedIdx = 0; seedIdx < 5; seedIdx++) {
                generatedSentences.add(state.generateSentence(startingField.getText(), false, 1.0f));
            }
        }
        renderSentenceBatch(batchContainer, cardCheckboxes, generatedSentences);

        Button generateBtn = UIFactory.button("Generate Sentences", "primary", () ->
                generateSentenceBatch(startingField, randomStartingWordsCheck, tempSpinner, countSpinner, selfIngestCheck,
                        batchContainer, cardCheckboxes, generatedSentences));
        generateBtn.setMinWidth(Region.USE_PREF_SIZE);

        HBox controlsRow = buildControlsRow(tempSpinner, countSpinner, generateBtn);

        ScrollPane batchScrollPane = new ScrollPane(batchContainer);
        batchScrollPane.setFitToWidth(true);
        batchScrollPane.setPrefHeight(240);
        VBox.setVgrow(batchScrollPane, Priority.ALWAYS);

        HBox batchActionsRow = buildBatchActionsRow(cardCheckboxes, generatedSentences);

        HBox checkboxRow = new HBox(15, selfIngestCheck, UIFactory.spacer(), randomStartingWordsCheck);

        return UIFactory.panel("Sentence generator",
                startRow, controlsRow, checkboxRow,
                UIFactory.label("GENERATED BATCH", "eyebrow"), batchScrollPane, batchActionsRow);
    }

    //Oudom Pach OTP220001 11/12/2026 Revised: Starting word placement and label
    /**************************************************************************
     * Selects the most frequent sentence-starting word from memory, capitalized
     * for display, defaulting to "It" when no corpus is loaded.
     *
     * @return Capitalized default starting word.
     **************************************************************************/
    private String resolveInitialStartingWord() {
        String topStarter = state.getWords().stream()
                .max(Comparator.comparingInt(AppState.WordItem::starts))
                .map(AppState.WordItem::text)
                .orElse("it");
        return topStarter.isEmpty()
                ? "It"
                : Character.toUpperCase(topStarter.charAt(0)) + topStarter.substring(1);
    }

    // Oudom Pach OTP220001 11/08/26 Revised: Combined DbRunner database random word lookup with in-memory fallback for offline resilience
    /**************************************************************************
     * Builds the starting word input row with a Random Word button that queries
     * the database when online or falls back to in-memory corpus words offline and
     * Random Starting Word CheckBox which disables the button and TextField and
     * tells the generator to give each sentence a unique random starting word.
     *
     * @param startingField TextField holding the seed word for generation.
     * @param randomStartingWordsCheck CheckBox signifying whether each sentence
     *                                 gets its own random starting word.
     * @return Configured HBox row.
     **************************************************************************/
    private HBox buildStartingWordRow(TextField startingField, CheckBox randomStartingWordsCheck) {
        Button randomWordBtn = UIFactory.button("Random Word", "", () -> {
            if (state.isDatabaseConnected()) {
                dbRunner.rundb(DatabaseManager::getRandomWord, word -> {
                    if (word == null) {
                        state.setStatus("No words in the DB yet, import text first.");
                    } else {
                        startingField.setText(Character.toUpperCase(word.charAt(0)) + word.substring(1));
                    }
                }, "Could not get random word from DB: ");
            } else if (!state.getWords().isEmpty()) {
                String picked = state.getWords().get(random.nextInt(state.getWords().size())).text();
                startingField.setText(Character.toUpperCase(picked.charAt(0)) + picked.substring(1));
            }
        });

        randomStartingWordsCheck.selectedProperty().addListener((observable, oldValue, newValue) -> {
            if(newValue)
            {
                startingField.setDisable(true);
                randomWordBtn.setDisable(true);
            }
            else
            {
                startingField.setDisable(false);
                randomWordBtn.setDisable(false);
            }
        });


        Label startLabel = new Label("Starting Word");
        startLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox startRow = new HBox(10, startLabel, startingField, randomWordBtn);
        startRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(startingField, Priority.ALWAYS);
        return startRow;
    }

    /**************************************************************************
     * Creates and configures the numeric spinner for temperature scaling
     * (0.0 to 5.0), disabled automatically when Weighted Probabilistic mode
     * is selected.
     *
     * @return Configured temperature Spinner.
     **************************************************************************/
    private Spinner<Double> createTemperatureSpinner() {
        Spinner<Double> tempSpinner = new Spinner<>(0, 5, 1.0, 0.1);
        tempSpinner.setEditable(true);
        tempSpinner.setPrefWidth(75);
        tempSpinner.setMinWidth(65);
        tempSpinner.disableProperty().bind(algorithmBox.valueProperty().isEqualTo("Weighted Probabilistic"));

        // Restrict keyboard input to valid non-negative decimal numbers
        tempSpinner.getEditor().setTextFormatter(new TextFormatter<Double>(change ->
                change.getControlNewText().matches("\\d*(\\.\\d*)?") ? change : null));

        // Commit manual edits on focus loss; reset to 1.0 if left blank or invalid
        tempSpinner.focusedProperty().addListener((obs, wasFocused, isNowFocused) -> {
            if (!isNowFocused) {
                try {
                    tempSpinner.commitValue();
                    state.setTemperature(tempSpinner.getValue());
                } catch (Exception ex) {
                    tempSpinner.getValueFactory().setValue(1.0);
                    tempSpinner.getEditor().setText("1.0");
                }
            }
        });
        return tempSpinner;
    }

    //Oudom Pach OTP220001 11/12/2026 Revised batch count field to type in it.
    /**************************************************************************
     * Creates and configures the integer spinner controlling how many
     * sentences are generated per batch (1 to 25).
     *
     * @return Configured batch count Spinner.
     **************************************************************************/
    private Spinner<Integer> createBatchCountSpinner() {
        Spinner<Integer> countSpinner = new Spinner<>(1, 25, 5);
        countSpinner.setEditable(true);
        countSpinner.setPrefWidth(75);
        countSpinner.setMinWidth(65);

        countSpinner.getEditor().setTextFormatter(new TextFormatter<Integer>(change ->
                change.getControlNewText().matches("\\d*") ? change : null));

        countSpinner.focusedProperty().addListener((obs, wasFocused, isNowFocused) -> {
            if (!isNowFocused) {
                try {
                    countSpinner.commitValue();
                } catch (Exception ex) {
                    countSpinner.getValueFactory().setValue(5);
                }
            }
        });
        return countSpinner;
    }

    /**************************************************************************
     * Arranges the algorithm selector, temperature spinner, batch count
     * spinner, and primary Generate button into a horizontal control bar.
     *
     * @param tempSpinner  Temperature scaling spinner.
     * @param countSpinner Batch size spinner.
     * @param generateBtn  Primary action button to run generation.
     * @return Configured HBox containing all generation controls.
     **************************************************************************/
    private HBox buildControlsRow(Spinner<Double> tempSpinner,
                                  Spinner<Integer> countSpinner,
                                  Button generateBtn) {
        VBox algoColumn = new VBox(5, new Label("Algorithm"), algorithmBox);
        HBox.setHgrow(algoColumn, Priority.ALWAYS);
        VBox tempColumn = new VBox(5, new Label("Temp"), tempSpinner);
        VBox countColumn = new VBox(5, new Label("Batch Count"), countSpinner);

        HBox controlsRow = new HBox(10, algoColumn, tempColumn, countColumn, generateBtn);
        controlsRow.setAlignment(Pos.BOTTOM_LEFT);
        return controlsRow;
    }

    // Oudom Pach OTP220001 11/3/2026 Revised: Connected sentence generation to Markov algorithm and self-ingestion
    // Logic for generating sentences using the active algorithm
    /**************************************************************************
     * Generates a new batch of sentences using the selected algorithm, logs
     * them to session history, persists them to the database (and optionally
     * self-ingests them), and refreshes the UI cards.
     *
     * @param startingField      Input field containing the seed word.
     * @param tempSpinner        Spinner holding the temperature value.
     * @param countSpinner       Spinner holding the batch count.
     * @param selfIngestCheck    Toggle indicating whether to train on output.
     * @param batchContainer     VBox holding rendered sentence cards.
     * @param cardCheckboxes     List tracking selection checkboxes per card.
     * @param generatedSentences Mutable list storing the current batch text.
     **************************************************************************/
    private void generateSentenceBatch(TextField startingField,
                                       CheckBox randomStartingWordsCheck,
                                       Spinner<Double> tempSpinner,
                                       Spinner<Integer> countSpinner,
                                       CheckBox selfIngestCheck,
                                       VBox batchContainer,
                                       List<CheckBox> cardCheckboxes,
                                       List<String> generatedSentences) {
        try {
            countSpinner.commitValue();
            tempSpinner.commitValue();
        } catch (Exception ignored) {
            // Keep existing valid spinner values if unparsable text was entered
        }

        generatedSentences.clear();
        String selectedAlgo = algorithmBox.getValue();
        boolean useTemperature = "Temperature".equals(selectedAlgo);
        float temperatureVal = tempSpinner.getValue().floatValue();

        boolean randomize = randomStartingWordsCheck.isSelected();
        //if the database is working, grab all random starting words
        //at once before generating all the sentences
        if(randomize && state.isDatabaseConnected()) {
            dbRunner.rundb(db -> {
                List<String> randomStarters = new ArrayList<>(countSpinner.getValue());
                for(int sentenceIdx = 0; sentenceIdx < countSpinner.getValue(); sentenceIdx++) {
                    String word = db.getRandomWord();
                    //word "I" serves as a fallback in case word cannot be gotten.
                    randomStarters.add(word != null ? (word) : "I");
                }
                return randomStarters;
            }, starters -> {
                for(String word : starters) {
                    String sentence = state.generateSentence(word, useTemperature, temperatureVal);
                    generatedSentences.add(sentence);
                    state.getHistory().add(new LogItem(sentence, UIFactory.now(), selectedAlgo));
                }
                persistAndRenderSentenceBatch(selfIngestCheck, batchContainer, cardCheckboxes, generatedSentences, selectedAlgo);
            }, "Could not get random words from DB: ");
        }
        else
        {
            String startingWord = startingField.getText();
            startingWord = Character.toUpperCase(startingWord.charAt(0)) + startingWord.substring(1);

            for (int sentenceIdx = 0; sentenceIdx < countSpinner.getValue(); sentenceIdx++) {
                if(randomize) {
                    startingWord = state.getWords().get(random.nextInt(state.getWords().size())).text();
                    startingWord = Character.toUpperCase(startingWord.charAt(0)) + startingWord.substring(1);
                }
                String sentence = state.generateSentence(startingWord, useTemperature, temperatureVal);
                generatedSentences.add(sentence);
                state.getHistory().add(new LogItem(sentence, UIFactory.now(), selectedAlgo));
            }
            persistAndRenderSentenceBatch(selfIngestCheck, batchContainer, cardCheckboxes, generatedSentences, selectedAlgo);
        }
    }

    /**************************************************************************
     * Persists a newly generated batch of sentences to the MySQL database on a
     * background thread (and optionally ingests their words/transitions back
     * into the corpus when self-ingest is enabled, or updates in-memory state
     * if offline), notifies dependent views of data changes, and refreshes the
     * sentence cards in the UI.
     *
     * @param selfIngestCheck    Toggle indicating whether generated sentences
     *                           should be fed back into the training corpus.
     * @param batchContainer     VBox container holding the rendered sentence cards.
     * @param cardCheckboxes     List populated with selection checkboxes for each card.
     * @param generatedSentences Batch of generated sentences to save and display.
     * @param selectedAlgo       Name of the generation algorithm used for the batch.
     **************************************************************************/
    private void persistAndRenderSentenceBatch(CheckBox selfIngestCheck,
                                               VBox batchContainer,
                                               List<CheckBox> cardCheckboxes,
                                               List<String> generatedSentences,
                                               String selectedAlgo) {
        List<String> batchSnapshot = new ArrayList<>(generatedSentences);
        boolean shouldSelfIngest = selfIngestCheck.isSelected();

        if (state.isDatabaseConnected()) {
            dbRunner.rundb(db -> {
                db.addGeneratedSentences(batchSnapshot, selectedAlgo, shouldSelfIngest);
                return shouldSelfIngest ? CorpusRepository.ingestSentences(db, batchSnapshot) : null;
            }, result -> {
                state.notifiDataChanged();
                if (result == null || result.totalWords() == 0) {
                    state.setStatus("Saved " + batchSnapshot.size() + " generated sentences");
                    return;
                }
                state.applyIngestedWords(result.words(), result.transitions());
                state.setStatus("Saved " + batchSnapshot.size() + " generated sentences");
            }, "Could not save generated sentences: ");
        } else if (shouldSelfIngest) {
            selfIngest(batchSnapshot);
        }

        renderSentenceBatch(batchContainer, cardCheckboxes, generatedSentences);
    }

    /**************************************************************************
     * Rebuilds the visual sentence cards inside the batch scroll pane so the
     * user can inspect, check, or individually append generated sentences.
     *
     * @param batchContainer     VBox container inside the ScrollPane.
     * @param cardCheckboxes     List populated with each card's CheckBox.
     * @param generatedSentences Sentences to display as cards.
     **************************************************************************/
    private void renderSentenceBatch(VBox batchContainer,
                                     List<CheckBox> cardCheckboxes,
                                     List<String> generatedSentences) {
        batchContainer.getChildren().clear();
        cardCheckboxes.clear();

        if (generatedSentences.isEmpty()) {
            batchContainer.getChildren().add(UIFactory.label(
                    "No sentences generated yet. Click 'Generate Sentences' above to build sentences from your database.",
                    "helper-text"));
            return;
        }

        for (String sentence : generatedSentences) {
            CheckBox selectBox = new CheckBox();
            cardCheckboxes.add(selectBox);

            Label sentenceLabel = new Label(sentence);
            sentenceLabel.setWrapText(true);
            sentenceLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(sentenceLabel, Priority.ALWAYS);

            Button addSingleBtn = UIFactory.button("Add to Text", "", () -> appendToEditor(sentence));
            addSingleBtn.setMinWidth(Region.USE_PREF_SIZE);

            HBox cardRow = new HBox(10, selectBox, sentenceLabel, addSingleBtn);
            cardRow.setAlignment(Pos.CENTER_LEFT);
            cardRow.getStyleClass().add("sentence-card");
            batchContainer.getChildren().add(cardRow);
        }
    }

    //Oudom Pach OTP220001 11/12/2026: Hbox to set alignment
    //Oudom Pach OTP220001 11/12/2026 fix alignment of button to make it spaced
    /**************************************************************************
     * Builds the footer action bar allowing the user to append either checked
     * sentences or the entire generated batch into the composition editor.
     *
     * @param cardCheckboxes     Selection checkboxes corresponding to each card.
     * @param generatedSentences Current batch of generated sentences.
     * @return Configured HBox action bar.
     **************************************************************************/
    private HBox buildBatchActionsRow(List<CheckBox> cardCheckboxes, List<String> generatedSentences) {
        Button addSelectedBtn = UIFactory.button("Add Selected to Body of Text", "", () -> {
            for (int cardIdx = 0; cardIdx < generatedSentences.size(); cardIdx++) {
                if (cardIdx < cardCheckboxes.size() && cardCheckboxes.get(cardIdx).isSelected()) {
                    appendToEditor(generatedSentences.get(cardIdx));
                }
            }
        });

        Button addAllBtn = UIFactory.button("Add All to Body of Text", "",
                () -> appendToEditor(String.join(" ", generatedSentences)));

        HBox actionsRow = new HBox(10, addSelectedBtn, UIFactory.spacer(), addAllBtn);
        actionsRow.setAlignment(Pos.CENTER_LEFT);
        return actionsRow;
    }

    /**
     * Fills the suggestion menu with prefix completions for the word currently being typed.
     * @param choices The matching words, most likely first
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private void showChoices(List<String> choices) {
        if (choices == null || choices.isEmpty()) {
            suggestionsMenu.hide();
            return;
        }
        suggestionsMenu.getItems().clear();
        topSuggestedWord = choices.get(0);
        for (int i = 0; i < choices.size(); i++) {
            String choice = choices.get(i);
            MenuItem item = new MenuItem((i + 1) + ".  " + choice);
            item.setOnAction(e -> {
                acceptSuggestion(choice);
                suggestionsMenu.hide();
            });
            suggestionsMenu.getItems().add(item);
        }
        presentSuggestions(suggestionsMenu);
    }

    /**
     * Fills the suggestion menu with the next-word choices and their percentages after a space is typed.
     * @param suggestions The menu shown under the editor
     * @param topWordForTab Holds the first choice so Tab can insert it
     * @param temperature True when the Temperature algorithm should weight the follow words
     * @param lastWord The word that was just finished
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private void showNextWordMenu(ContextMenu suggestions, String[] topWordForTab, boolean temperature, String lastWord) {
        if (lastWord == null || lastWord.isEmpty()) {
            suggestions.hide();
            return;
        }
        ArrayList<TransitionData> nextWords = state.getTransitions(temperature, lastWord);
        if (nextWords == null || nextWords.isEmpty()) {
            suggestions.hide();
            return;
        }
        suggestions.getItems().clear();

        long totalSum = 0;
        for (TransitionData t : nextWords)
            totalSum += t.getFrequency();

        topWordForTab[0] = nextWords.getFirst().getNextWord();
        int limit = Math.min(5, nextWords.size());
        for (int wordChoice = 0; wordChoice < limit; wordChoice++) {
            TransitionData entry = nextWords.get(wordChoice);
            String choice = entry.getNextWord();
            double pct = (entry.getFrequency() * 100.0) / Math.max(1, totalSum);
            MenuItem item = new MenuItem(String.format("%d.  %-15s (%4.1f%%)", wordChoice + 1, choice, pct));
            item.setOnAction(e -> {
                acceptSuggestion(choice);
                suggestions.hide();
            });
            suggestions.getItems().add(item);
        }
        presentSuggestions(suggestions);
    }

    /**
     * Opens the suggestion menu under the editor when it is not already open.
     * @param suggestions The menu to show
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private void presentSuggestions(ContextMenu suggestions) {
        if (!suggestions.isShowing())
            suggestions.show(editor, Side.BOTTOM, 20, -120);
    }

    /**
     * Returns the letters of the word that ends at the given index.
     * @param text The editor text
     * @param end The index just after the word
     * @return The word ending at that index, or blank when none is there
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private static String wordEndingAt(String text, int end) {
        int start = end;
        while (start > 0 && Character.isLetterOrDigit(text.charAt(start - 1)))
            start--;
        return text.substring(start, end);
    }

    /**
     * Finds the start and end of the word that contains the given index.
     * @param text The editor text
     * @param index A position inside or just after the word being typed
     * @return The start index and the end index of that word
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private static int[] tokenBounds(String text, int index) {
        int start = Math.min(Math.max(index, 0), text.length());
        int end = start;
        while (start > 0 && Character.isLetterOrDigit(text.charAt(start - 1)))
            start--;
        while (end < text.length() && Character.isLetterOrDigit(text.charAt(end)))
            end++;
        return new int[]{start, end};
    }

    /**
     * Returns the finished word that comes before the word currently being typed.
     * @param text The editor text
     * @param tokenStart The index where the current word begins
     * @return That previous word, or blank at the start of the text
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private static String previousWord(String text, int tokenStart) {
        int end = tokenStart;
        while (end > 0 && Character.isWhitespace(text.charAt(end - 1)))
            end--;
        return TextSanitizer.sanitize(wordEndingAt(text, end));
    }

    /**
     * Orders the loaded words that start with the typed prefix, putting words that follow the previous word first.
     * @param previous The finished word before the one being typed, or blank when there is no previous word
     * @param prefix The letters typed so far for the current word
     * @return Up to five completions, most likely first
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private List<String> localCompletions(String previous, String prefix) {
        Map<String, Integer> follows = state.getTransitions().getOrDefault(previous, Map.of());
        List<AppState.WordItem> matches = new ArrayList<>();
        for (AppState.WordItem word : state.getWords()) {
            if (word.text().startsWith(prefix))
                matches.add(word);
        }
        matches.sort((left, right) -> {
            boolean leftFollows = follows.containsKey(left.text());
            boolean rightFollows = follows.containsKey(right.text());
            if (leftFollows != rightFollows)
                return leftFollows ? -1 : 1;
            int leftWeight = leftFollows ? follows.get(left.text()) : left.total();
            int rightWeight = rightFollows ? follows.get(right.text()) : right.total();
            int byWeight = Integer.compare(rightWeight, leftWeight);
            if (byWeight != 0)
                return byWeight;
            return left.text().compareTo(right.text());
        });
        List<String> choices = new ArrayList<>();
        for (int i = 0; i < Math.min(5, matches.size()); i++)
            choices.add(matches.get(i).text());
        return choices;
    }

    /**
     * Writes the chosen suggestion into the editor, replacing the partial word or inserting it after a space.
     * @param choice The word selected from the menu
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private void acceptSuggestion(String choice) {
        applyingSuggestion = true;
        try {
            String text = editor.getText() == null ? "" : editor.getText();
            int caret = Math.min(editor.getCaretPosition(), text.length());
            if (caret == 0 || !Character.isLetterOrDigit(text.charAt(caret - 1))) {
                editor.insertText(caret, choice);
                return;
            }
            int start = caret;
            while (start > 0 && Character.isLetterOrDigit(text.charAt(start - 1)))
                start--;
            editor.replaceText(start, caret, choice);
        } finally {
            applyingSuggestion = false;
        }
    }

    /**************************************************************************
     * Appends a sentence to the composition editor with proper leading/trailing
     * spacing and updates the application status bar.
     *
     * @param sentence Sentence text to insert at the end of the composition.
     **************************************************************************/
    private void appendToEditor(String sentence) {
        String currentText = editor.getText();
        String leadingSpace = (currentText.endsWith(" ") || currentText.isEmpty()) ? "" : " ";
        editor.appendText(leadingSpace + sentence + " ");
        state.setStatus("Added to composition");
    }

    //helper method to hand the generated sentances to the runner then update memory on successful saves
    // Ayush Kafley axk220116 11/18/2026: updated self ingestion and saving to DB
    /**************************************************************************
     * Ingests a list of sentences into the MySQL database on a background
     * thread when connected, or updates the in-memory corpus offline.
     *
     * @param sentences List of completed or generated sentences to ingest.
     **************************************************************************/
    private void selfIngest(List<String> sentences) {
        if (state.isDatabaseConnected()) {
            dbRunner.rundb(db -> CorpusRepository.ingestSentences(db, sentences), result -> {
                if (result.totalWords() == 0) {
                    return;
                }
                state.applyIngestedWords(result.words(), result.transitions());
                state.setStatus("Self-ingested " + result.totalWords() + " words into the Database");
            }, "Could not self-ingest: ");
        } else {
            try {
                CorpusRepository.SentanceResult result = CorpusRepository.ingestSentences(null, sentences);
                state.applyIngestedWords(result.words(), result.transitions());
                state.setStatus("Self-ingested " + result.totalWords() + " words into the Database");
            } catch (SQLException sqlEx) {
                state.setStatus("Could not self-ingest: " + sqlEx.getMessage());
            }
        }
    }

    //helper method to check if the period belongs to a abbrivation
    /**************************************************************************
     * Checks whether a period at the specified index terminates a known
     * abbreviation (e.g., "Mr.", "Dr.") rather than ending a full sentence.
     *
     * @param text        Full editor text containing the period.
     * @param periodIndex Zero-based index of the period character.
     * @return True if the token before the period is a known abbreviation.
     **************************************************************************/
    private static boolean endsWithAbbreviation(String text, int periodIndex) {
        int wordStart = periodIndex;
        while (wordStart > 0 && !Character.isWhitespace(text.charAt(wordStart - 1))) {
            wordStart--;
        }
        String candidateWord = text.substring(wordStart, periodIndex).toLowerCase(Locale.ROOT);
        return GutenbergIngestor.ABBREVIATIONS.contains(candidateWord);
    }
}
