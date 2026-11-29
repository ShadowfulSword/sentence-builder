// Oudom Pach OTP220001 10/20/2026 Initial Creation: Composition text editor and sentence generator tab
// Ayush Kafley axk220167 11/05/2026 Revised: Integrated DbRunner for database-driven random word selection
// Andrew Park AXP220253 11/16/2026 Revised: Implemented spinner UI for temperature algo driven sentence gen
// Oudom Pach OTP220001 11/19/26 Revised: Bug fix to remove trailing space when inserting suggested word
package frontend.views;

import backend.Database.DatabaseManager;
import backend.Ingestion.CorpusRepository;
import backend.Ingestion.GutenbergIngestor;
import backend.Ingestion.TextSanitizer;
import backend.Database.TransitionData;
import frontend.DbRunner;
import frontend.UIFactory;
import frontend.state.AppState;
import frontend.state.AppState.LogItem;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.collections.ListChangeListener;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.*;

import java.sql.SQLException;
import java.util.*;

/* Tab 1:
    Makes the text editor and interactive sentence generator on the left and right hand side encapsulating it.
 */
public class EditorView {
    private final AppState state;
    private final TextArea editor = new TextArea();
    private final Random random = new Random();
    //true while a menu choice is being written, so that edit does not open another menu
    private boolean applyingSuggestion;
    //runner object to call all DB transactions on a background thread to not freeze the app
    private final DbRunner dbRunner;

    public EditorView(AppState state) {
        this.state = state;
        this.dbRunner = new DbRunner(state);
    }

    public Node build() {
        editor.setWrapText(true);
        editor.getStyleClass().add("composition");
        editor.setPrefHeight(340);
        editor.setPromptText("Type your composition here, or generate and add sentences from the right panel...");

        // Oudom Pach OTP220001 11/3/2026 Revised: Added dynamic predictive suggestions and TAB auto-complete
        // Holds the top suggested word so typing TAB automatically chooses it
        final String[] topWordForTab = new String[1];

        ComboBox<String> algorithm = new ComboBox<>(FXCollections.observableArrayList("Weighted Probabilistic", "Temperature"));
        algorithm.getSelectionModel().selectFirst();
        algorithm.setMaxWidth(Double.MAX_VALUE);


        // The editor.text listener watches every character and predicts the next word when space is typed
        //Ayush kafley axk220167 11/12/2026 updated so the lastword uses TextSanitizer's sanitize
        ContextMenu suggestions = new ContextMenu();
        suggestions.setOnShown(e -> Platform.runLater(editor::requestFocus));
        // The popup takes keyboard focus when it opens. Send typed letters back to the editor
        // so the word being typed stays intact and the following space can open the next-word menu.
        suggestions.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                suggestions.hide();
                e.consume();
            } else if (e.getCode() == KeyCode.TAB) {
                e.consume();
                String pick = topWordForTab[0];
                suggestions.hide();
                if (pick != null)
                    acceptSuggestion(pick);
            } else if (e.getCode() == KeyCode.SPACE) {
                editor.insertText(editor.getCaretPosition(), " ");
                e.consume();
            }
        });
        suggestions.addEventFilter(KeyEvent.KEY_TYPED, e -> {
            String ch = e.getCharacter();
            if (ch == null || ch.isEmpty() || ch.charAt(0) == ' ' || Character.isISOControl(ch.charAt(0))) {
                e.consume();
                return;
            }
            editor.insertText(editor.getCaretPosition(), ch);
            e.consume();
        });
        editor.textProperty().addListener((o, old, value) -> {
            topWordForTab[0] = null;
            if (applyingSuggestion) {
                suggestions.hide();
                return;
            }
            if (value == null || (!editor.isFocused() && !suggestions.isShowing())) {
                suggestions.hide();
                return;
            }

            String before = old == null ? "" : old;
            int start = 0;
            int oldEnd = before.length();
            int newEnd = value.length();
            int shared = Math.min(oldEnd, newEnd);
            while (start < shared && before.charAt(start) == value.charAt(start))
                start++;
            while (oldEnd > start && newEnd > start
                    && before.charAt(oldEnd - 1) == value.charAt(newEnd - 1)) {
                oldEnd--;
                newEnd--;
            }
            String inserted = value.substring(start, newEnd);

            // A space finishes the word. Suggest the next word from that word, not from a prefix lookup.
            if (!inserted.isEmpty() && Character.isWhitespace(inserted.charAt(inserted.length() - 1))) {
                int wordEnd = newEnd;
                while (wordEnd > start && Character.isWhitespace(value.charAt(wordEnd - 1)))
                    wordEnd--;
                showNextWordMenu(suggestions, topWordForTab,
                        "Temperature".equals(algorithm.getValue()),
                        TextSanitizer.sanitize(wordEndingAt(value, wordEnd)));
                return;
            }

            int[] bounds = tokenBounds(value, newEnd);
            String prefix = TextSanitizer.sanitize(value.substring(bounds[0], bounds[1]));
            if (prefix.isEmpty() || prefix.indexOf(' ') >= 0) {
                suggestions.hide();
                return;
            }
            // Words are already loaded from MySQL, so this stays on the keystroke instead of waiting on a new connection.
            showChoices(suggestions, topWordForTab, localCompletions(previousWord(value, bounds[0]), prefix));
        });

        // Oudom Pach OTP220001 11/19/26 Bug fix: Removed extra trailing space on TAB auto-complete
        // Listens for TAB when suggestions are open to accept the top word; ESC dismisses
        editor.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.TAB && suggestions.isShowing() && topWordForTab[0] != null) {
                e.consume();
                suggestions.hide();
                acceptSuggestion(topWordForTab[0]);
            } else if (e.getCode() == KeyCode.ESCAPE) {
                suggestions.hide();
            }
        });

        //written by Ayush Kafley (axk220167)
        //ingest a full sentence once the user finishes it with (./!/?)
        final int[] ingestedUpTo = {0};
        editor.textProperty().addListener((o, oldV, newV) ->{
            if(newV == null){
                ingestedUpTo[0] = 0;
                return;
            }

            //text changed via add to text or clear. A suggestion menu can hold focus while the user is still typing.
            if(!editor.isFocused() && !suggestions.isShowing()){
                ingestedUpTo[0] = newV.length();
                return;
            }

            //text was delteted
            if(newV.length() < ingestedUpTo[0])
                ingestedUpTo[0] = newV.length();

            //single char typed
            if(oldV == null || newV.length() != oldV.length() + 1)
                return;

            //where was the char inserted
            int i = 0;
            while((i < oldV.length()) && (oldV.charAt(i) == newV.charAt(i)))
                i++;

            //added char was inside already ingested sentence -> change the marker
            if(i < ingestedUpTo[0]){
                ingestedUpTo[0] ++;
                return;
            }

            char c = newV.charAt(i);
            if(c == '.' || c == '!' || c == '?'){
                //check if . means abbriviations and not end of sentence
                if(c == '.' && endsWithAbb(newV, i))
                    return;
                String sentence = newV.substring(ingestedUpTo[0], i + 1); //mark new sentane -> since last ingested
                ingestedUpTo[0] = i + 1;
                if(!sentence.isBlank())
                    selfIngest(List.of(sentence));
            }
        });

        // Live word and character counter styled in white
        Label counter = UIFactory.label("0 words · 0 characters", "helper-text");
        editor.textProperty().addListener((o, a, b) ->
                counter.setText((b == null || b.isBlank() ? 0 : b.trim().split("\\s+").length)
                        + " words · " + (b == null ? 0 : b.length()) + " characters"));

        Label suggestionHint = UIFactory.label(
                state.isDatabaseConnected()
                        ? "Live probabilistic suggestions powered by MySQL corpus."
                        : "Demo suggestions · Connect database or import corpus to train.",
                "helper-text");

        VBox left = UIFactory.panel("Composition",
                editor,
                UIFactory.label("Click/Tab to choose a suggested word, or keep typing to ignore.", "helper-text"),
                suggestionHint,
                counter,
                UIFactory.button("Clear text", "", editor::clear));
        VBox.setVgrow(editor, Priority.ALWAYS);

        // Starting word text field: pick the most common starting word from the database if available
        String defaultStartingWord = state.getWords().stream()
                .max(Comparator.comparingInt(AppState.WordItem::starts))
                .map(AppState.WordItem::text)
                .orElse("it");
        String formattedStart = (defaultStartingWord.isEmpty())
                ? "It"
                : Character.toUpperCase(defaultStartingWord.charAt(0)) + defaultStartingWord.substring(1);

        TextField starting = new TextField(formattedStart);
        starting.setPromptText("Starting word");
        // Oudom Pach OTP220001 11/08/26 Revised: Combined DbRunner database random word lookup with in-memory fallback for offline resilience
        Button randomWord = UIFactory.button("Random Word", "", () -> {
            if (state.isDatabaseConnected()) {
                dbRunner.rundb(DatabaseManager::getRandomWord, word -> {
                    if (word == null) {
                        state.setStatus("No words in the DB yet, import text first.");
                    } else {
                        starting.setText(Character.toUpperCase(word.charAt(0)) + word.substring(1));
                    }
                }, "Could not get random word from DB: ");
            } else if (!state.getWords().isEmpty()) {
                String picked = state.getWords().get(random.nextInt(state.getWords().size())).text();
                starting.setText(Character.toUpperCase(picked.charAt(0)) + picked.substring(1));
            }
        });
        //Oudom Pach OTP220001 11/12/2026 Revised: Starting word placement and label
        Label startLabel = new Label("Starting Word");
        startLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox startRow = new HBox(10, startLabel, starting, randomWord);
        startRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(starting, Priority.ALWAYS);


        Spinner<Double> tempSpinner = new Spinner<>(0, 5, 1.0, 0.1);
        tempSpinner.setEditable(true);
        tempSpinner.setPrefWidth(75);
        tempSpinner.setMinWidth(65);
        tempSpinner.disableProperty().bind(algorithm.valueProperty().isEqualTo("Weighted Probabilistic"));

        // Restrict input to non-negative decimal digits only
        tempSpinner.getEditor().setTextFormatter(new TextFormatter<Double>(change ->
            change.getControlNewText().matches("\\d*(\\.\\d*)?") ? change : null));

        // Commit typed value when focus is lost, revert to 1.0 if empty/invalid
        tempSpinner.focusedProperty().addListener((o, wasFocused, isNowFocused) -> {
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
        VBox tempBox = new VBox(5, new Label("Temp"), tempSpinner);

        Spinner<Integer> count = new Spinner<>(1, 25, 5);
        //Oudom Pach OTP220001 11/12/2026 Revised batch count field to type in it.
        count.setEditable(true);
        count.setPrefWidth(75);
        count.setMinWidth(65);

        // Restrict input to digits only
        count.getEditor().setTextFormatter(new TextFormatter<Integer>(change ->
                change.getControlNewText().matches("\\d*") ? change : null));

        // Commit typed value when focus is lost
        count.focusedProperty().addListener((o, wasFocused, isNowFocused) -> {
            if (!isNowFocused) {
                try {
                    count.commitValue();
                } catch (Exception ex) {
                    count.getValueFactory().setValue(5);
                }
            }
        });

        VBox algoBox = new VBox(5, new Label("Algorithm"), algorithm);
        HBox.setHgrow(algoBox, Priority.ALWAYS);
        VBox countBox = new VBox(5, new Label("Batch Count"), count);

        CheckBox selfIngest = new CheckBox("Self-Ingest generated sentences into DB");
        VBox batch = new VBox(9);
        List<CheckBox> selections = new ArrayList<>();
        List<String> generated = new ArrayList<>();

        // Builds the sentence card rows in the scroll pane
        Runnable render = () -> {
            batch.getChildren().clear();
            selections.clear();

            if (generated.isEmpty()) {
                batch.getChildren().add(UIFactory.label("No sentences generated yet. Click 'Generate Sentences' above to build sentences from your database.", "helper-text"));
                return;
            }

            for (String sentence : generated) {
                CheckBox selected = new CheckBox();
                selections.add(selected);
                Label body = new Label(sentence);
                body.setWrapText(true);
                body.setMaxWidth(Double.MAX_VALUE);
                HBox.setHgrow(body, Priority.ALWAYS);

                Button add = UIFactory.button("Add to Text", "", () -> appendToEditor(sentence));
                add.setMinWidth(Region.USE_PREF_SIZE);

                HBox card = new HBox(10, selected, body, add);
                card.setAlignment(Pos.CENTER_LEFT);
                card.getStyleClass().add("sentence-card");
                batch.getChildren().add(card);
            }
        };
        //Oudom Pach OTP220001 11/12/2026 Added:
        // If the database is connected and has words, generate an initial batch using real Markov probabilities
        if (!state.getWords().isEmpty()) {
            for (int ix = 0; ix < 5; ix++) {
                generated.add(state.generateSentence(starting.getText(), false, 1.0f));
            }
        }
        render.run();

        // Oudom Pach OTP220001 11/3/2026 Revised: Connected sentence generation to Markov algorithm and self-ingestion
        // Logic for generating sentences using the active algorithm
        // Ayush Kafley axk220116 11/18/2026: updated self ingestion and saving to DB
        Button generate = UIFactory.button("Generate Sentences", "primary", () -> {
            try {
                count.commitValue();
                tempSpinner.commitValue();
            } catch (Exception ignored) {}
            generated.clear();

            boolean useTemp = "Temperature".equals(algorithm.getValue());
            float tempVal = tempSpinner.getValue().floatValue();

            for (int iSen = 0; iSen < count.getValue(); iSen++) {
                String sentence = state.generateSentence(starting.getText(), useTemp, tempVal);
                generated.add(sentence);
                state.getHistory().add(new LogItem(sentence, UIFactory.now(), algorithm.getValue()));
            }
            //save to the DB
            List<String> batchSentence = new ArrayList<>(generated);
            String algo = algorithm.getValue();
            boolean ingest = selfIngest.isSelected();
            if(state.isDatabaseConnected()){
                dbRunner.rundb(db -> {
                    db.addGeneratedSentences(batchSentence, algo, ingest);
                    return ingest ? CorpusRepository.ingestSentences(db, batchSentence) : null;
                }, result -> {
                    state.notifiDataChanged(); //signal that the generated sentances have been added to the DB for report
                    if(result == null || result.totalWords() == 0){
                        state.setStatus("Saved " + batchSentence.size() + " generated Sentances");
                        return;
                    }
                    state.applyIngestedWords(result.words(), result.transitions());
                    state.setStatus("Saved " + batchSentence.size() + " generated sentences ");
                }, "Could not save generated sentances: ");
            } else if (ingest)
                selfIngest(batchSentence); //pass to save offline in memory
            render.run();
        });
        //Oudom Pach OTP220001 11/12/2026: Hbox to set alignment
        generate.setMinWidth(Region.USE_PREF_SIZE);

        HBox controls = new HBox(10, algoBox, tempBox, countBox, generate);
        controls.setAlignment(Pos.BOTTOM_LEFT);

        ScrollPane list = new ScrollPane(batch);
        list.setFitToWidth(true);
        list.setPrefHeight(240);
        VBox.setVgrow(list, Priority.ALWAYS);

        HBox actions = new HBox(10,
                UIFactory.button("Add Selected to Body of Text", "", () -> {
                    for (int sentenceId = 0; sentenceId < generated.size(); sentenceId++) {
                        if (sentenceId < selections.size() && selections.get(sentenceId).isSelected()) {
                            appendToEditor(generated.get(sentenceId));
                        }
                    }
                }),
                //Oudom Pach OTP220001 11/12/2026 fix alignment of button to make it spaced
                UIFactory.spacer(),
                UIFactory.button("Add All to Body of Text", "", () -> appendToEditor(String.join(" ", generated))));
        actions.setAlignment(Pos.CENTER_LEFT);

        VBox right = UIFactory.panel("Sentence generator",
                startRow, controls, selfIngest,
                UIFactory.label("GENERATED BATCH", "eyebrow"), list, actions);

        SplitPane split = new SplitPane(left, right);
        split.setDividerPositions(0.60);

        return UIFactory.page(
                "From a single word to something more.",
                "Write naturally, explore what comes next, or let probability lead the way.",
                split);
    }

    /**
     * Fills the suggestion menu with prefix completions for the word currently being typed.
     * @param suggestions The menu shown under the editor
     * @param topWordForTab Holds the first choice so Tab can insert it
     * @param choices The matching words, most likely first
     * @DateWritten 11/28/26
     * @author Alex Chan
     */
    private void showChoices(ContextMenu suggestions, String[] topWordForTab, List<String> choices) {
        if (choices == null || choices.isEmpty()) {
            suggestions.hide();
            return;
        }
        suggestions.getItems().clear();
        topWordForTab[0] = choices.get(0);
        for (int i = 0; i < choices.size(); i++) {
            String choice = choices.get(i);
            MenuItem item = new MenuItem((i + 1) + ".  " + choice);
            item.setOnAction(e -> {
                acceptSuggestion(choice);
                suggestions.hide();
            });
            suggestions.getItems().add(item);
        }
        presentSuggestions(suggestions);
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

    private void appendToEditor(String sentence) {
        editor.appendText((editor.getText().endsWith(" ") || editor.getText().isEmpty() ? "" : " ") + sentence + " ");
        state.setStatus("Added to composition");
    }

    //helper method to hand the generated sentances to the runner then update memory on successful saves
    private void selfIngest(List<String> sentances) {
        if(state.isDatabaseConnected()){
            dbRunner.rundb(db -> CorpusRepository.ingestSentences(db, sentances), result -> {
                if(result.totalWords() == 0)
                    return;
                state.applyIngestedWords(result.words(), result.transitions());
                state.setStatus("Self-ingested " + result.totalWords() + " words into the Database");
            }, "Could not self-ingest: ");
        } else {
            //if no DB then keep it in memory only
            try {
                CorpusRepository.SentanceResult result = CorpusRepository.ingestSentences(null, sentances);
                state.applyIngestedWords(result.words(), result.transitions());
                state.setStatus(("Self-ingested " + result.totalWords() + " words into the Database"));
            } catch (SQLException e){
                state.setStatus("Could not self-ingest: " + e.getMessage());
            }
        }
    }

    //helper method to check if the period belongs to a abbrivation
    private static boolean endsWithAbb(String text, int index){
        int start = index;
        while(start > 0 && !Character.isWhitespace(text.charAt(start - 1)))
            start --;
        String word = text.substring(start, index).toLowerCase(Locale.ROOT);
        return GutenbergIngestor.ABBREVIATIONS.contains(word);
    }
}
