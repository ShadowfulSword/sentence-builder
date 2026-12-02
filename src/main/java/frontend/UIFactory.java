/* *****************************************************************************
 * CS 4485.0W1 - Senior Design Project
 * UIFactory Class
 *
 * Static UI component and styling factory (Factory Method pattern) used to
 * eliminate repetitive JavaFX boilerplate across views. Provides consistent
 * builders for styled labels, spacers, buttons, panels, page containers,
 * table columns, and formatted timestamps.
 *
 * Written by Oudom Pach (OTP220001) for CS 4485.0W1, Sentence-Builder Project,
 * starting October 20, 2026.
 * Revised by Oudom Pach (OTP220001) on November 3, 2026 (added table column
 * helper and helper-text label styles).
 * Documentation format updated on December 2, 2026 to match project standards.
 ******************************************************************************/

package frontend;

import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;

public final class UIFactory {
    /**
     * Private constructor to prevent instantiation of this static utility factory.
     */
    private UIFactory() {}

    /**
     * Creates a JavaFX Label and applies the given CSS style class when non-empty.
     *
     * @param text  Text to display in the label.
     * @param style CSS style class name, or empty string for default styling.
     * @return Configured Label instance.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public static Label label(String text, String style) {
        Label l = new Label(text);
        if (!style.isEmpty()) l.getStyleClass().add(style);
        return l;
    }

    /**
     * Creates a flexible horizontal Region that expands to push adjacent controls apart.
     *
     * @return Expanding Region spacer configured with Priority.ALWAYS.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    /**
     * Creates a styled Button bound to the specified click callback.
     *
     * @param text   Button caption text.
     * @param style  CSS style class name, or empty string for default styling.
     * @param action Callback executed when the button is clicked.
     * @return Configured Button instance.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public static Button button(String text, String style, Runnable action) {
        Button b = new Button(text);
        if (!style.isEmpty()) b.getStyleClass().add(style);
        b.setOnAction(e -> action.run());
        return b;
    }

    /**
     * Wraps child nodes inside a styled VBox card topped with a panel-title header.
     *
     * @param title    Header text shown at the top of the panel.
     * @param children Child JavaFX nodes placed vertically inside the panel.
     * @return Configured VBox styled with the "panel" CSS class.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public static VBox panel(String title, Node... children) {
        VBox box = new VBox(12);
        box.getStyleClass().add("panel");
        box.getChildren().add(label(title, "panel-title"));
        box.getChildren().addAll(children);
        return box;
    }

    /**
     * Builds a standard padded tab page layout with an eyebrow header, page title,
     * helper subtitle, and vertically expanding content container.
     *
     * @param title    Main page heading text.
     * @param subtitle Descriptive helper text displayed below the title.
     * @param content  Primary content node stretched to fill remaining vertical space.
     * @return Configured VBox representing the full tab layout.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026 Revised: 11/03/2026
     */
    public static VBox page(String title, String subtitle, Node content) {
        VBox page = new VBox(12,
                label("YOUR LANGUAGE LAB", "eyebrow"),
                label(title, "title"),
                label(subtitle, "helper-text"),
                content
        );
        page.setPadding(new Insets(25));
        VBox.setVgrow(content, Priority.ALWAYS);
        return page;
    }

    /**
     * Creates a read-only String TableColumn mapped by the given extractor function
     * and appends it directly to the target TableView.
     *
     * @param <T>   Row item type displayed in the TableView.
     * @param table Target TableView to receive the new column.
     * @param title Column header text.
     * @param value Mapping function extracting the display string from each row item.
     * @return The newly created and attached TableColumn.
     * @author Oudom Pach (OTP220001)
     * @DateWritten 11/03/2026
     */
    public static <T> TableColumn<T, String> column(TableView<T> table, String title, Function<T, String> value) {
        TableColumn<T, String> c = new TableColumn<>(title);
        c.setCellValueFactory(data -> new ReadOnlyStringWrapper(value.apply(data.getValue())));
        table.getColumns().add(c);
        return c;
    }

    /**
     * Formats the current local timestamp for display in UI history and corpus tables.
     *
     * @return Formatted timestamp string (e.g., "Nov 03, 14:25:10").
     * @author Oudom Pach (OTP220001)
     * @DateWritten 10/20/2026
     */
    public static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("MMM dd, HH:mm:ss"));
    }
}
