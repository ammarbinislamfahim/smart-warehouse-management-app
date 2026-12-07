package view;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.util.Locale;
import java.util.function.Function;

import javafx.beans.property.SimpleStringProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.shape.Circle;
import javafx.util.StringConverter;
import model.Product;

/**
 * Shared UI formatting, locale-safe parsing, and reusable table/form builders.
 */
public final class UiFormat {
    private static final NumberFormat CURRENCY = NumberFormat.getNumberInstance(Locale.US);

    static {
        CURRENCY.setMinimumFractionDigits(2);
        CURRENCY.setMaximumFractionDigits(2);
        CURRENCY.setGroupingUsed(true);
    }

    private UiFormat() {
    }

    public static String money(BigDecimal amount) {
        if (amount == null) {
            return "Tk 0.00";
        }
        return "Tk " + CURRENCY.format(amount);
    }

    public static String plainDecimal(BigDecimal amount) {
        return amount == null ? "0.00" : String.format(Locale.US, "%.2f", amount);
    }

    public static String integer(long value) {
        return String.format(Locale.US, "%,d", value);
    }

    /**
     * Reads DatePicker safely even if the user typed a date without pressing Enter.
     */
    public static LocalDate commitAndGetDate(DatePicker picker, String fieldName) {
        String text = picker.getEditor() == null ? "" : picker.getEditor().getText().trim();
        if (!text.isEmpty()) {
            try {
                LocalDate parsed = picker.getConverter().fromString(text);
                if (parsed != null) {
                    picker.setValue(parsed);
                    return parsed;
                }
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(fieldName + " must use YYYY-MM-DD format");
            }
        }
        LocalDate value = picker.getValue();
        if (value == null) {
            throw new IllegalArgumentException("Choose a valid " + fieldName.toLowerCase());
        }
        return value;
    }

    public static Label fieldLabel(String text) {
        var label = new Label(text);
        label.getStyleClass().add("field-label");
        return label;
    }

    public static Region spacer() {
        var r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    public static void configureProductCombo(ComboBox<Product> box) {
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(Product p) {
                return p == null ? "" : p.id() + " · " + p.name();
            }

            @Override
            public Product fromString(String string) {
                return null;
            }
        });
    }

    public static <T> TableColumn<T, String> textColumn(String title, double width, Function<T, String> mapper) {
        var col = new TableColumn<T, String>(title);
        col.setPrefWidth(width);
        col.setCellValueFactory(cell -> new SimpleStringProperty(mapper.apply(cell.getValue())));
        return col;
    }

    public static <T> TableColumn<T, String> monoColumn(String title, double width, Function<T, String> mapper) {
        var col = textColumn(title, width, mapper);
        col.setCellFactory(tc -> new TableCell<>() {
            {
                setAlignment(Pos.CENTER_LEFT);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("cell-mono");
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    getStyleClass().add("cell-mono");
                }
            }
        });
        return col;
    }

    public static <T> TableColumn<T, String> numberColumn(String title, double width, Function<T, String> mapper) {
        var col = textColumn(title, width, mapper);
        col.getStyleClass().add("col-number");
        col.setCellFactory(tc -> new TableCell<>() {
            {
                setAlignment(Pos.CENTER_RIGHT);
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().remove("cell-number");
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item);
                    getStyleClass().add("cell-number");
                }
            }
        });
        return col;
    }

    public static <T> TableColumn<T, String> badgeColumn(
            String title,
            double width,
            Function<T, String> labelMapper,
            Function<T, String> toneMapper
    ) {
        var col = textColumn(title, width, labelMapper);
        col.setCellFactory(tc -> new TableCell<>() {
            private final Circle dot = new Circle(3.5);
            private final Label text = new Label();
            private final HBox box = new HBox(6, dot, text);

            {
                setAlignment(Pos.CENTER_LEFT);
                box.setAlignment(Pos.CENTER_LEFT);
                box.setPadding(new Insets(2, 8, 2, 8));
                box.setMaxWidth(Control.USE_PREF_SIZE);
                box.getStyleClass().add("status-pill");
            }

            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                box.getStyleClass().removeAll("tone-ok", "tone-warn", "tone-danger", "tone-neutral");
                if (empty || item == null || getTableRow() == null || getTableRow().getItem() == null) {
                    setGraphic(null);
                    setText(null);
                } else {
                    String tone = toneMapper.apply(getTableRow().getItem());
                    text.setText(item);
                    box.getStyleClass().add(tone);
                    setGraphic(box);
                    setText(null);
                }
            }
        });
        return col;
    }
}
