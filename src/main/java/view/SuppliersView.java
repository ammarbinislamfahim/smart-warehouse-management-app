package view;

import java.util.List;
import java.util.Map;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import model.Supplier;

import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Suppliers directory with full CRUD management.
 */
public class SuppliersView {
    private final ResponsiveSplitPane root;

    public final TextField searchField = new TextField();
    public final Button resetFilterButton = new Button("Reset");
    public final TableView<Supplier> table = new TableView<>();

    public final Label formModeLabel = new Label("New supplier");
    public final Label inlineErrorLabel = new Label();
    public final TextField idField = new TextField();
    public final TextField nameField = new TextField();
    public final TextField contactField = new TextField();
    public final TextField emailField = new TextField();
    public final TextField phoneField = new TextField();
    public final TextField leadTimeField = new TextField("7");
    public final TextField addressField = new TextField();
    public final TextField notesField = new TextField();

    public final Button addButton = new Button("Add supplier");
    public final Button updateButton = new Button("Save changes");
    public final Button deleteButton = new Button("Delete");
    public final Button clearButton = new Button("New / Clear");

    private Map<String, Integer> skuCounts = Map.of();
    private String selectedOriginalId;

    public SuppliersView() {
        root = new ResponsiveSplitPane(buildTableCard(), buildFormCard(), 310);
    }

    public Node getRoot() {
        return root;
    }

    public String getSelectedOriginalId() {
        return selectedOriginalId;
    }

    public void showSuppliers(List<Supplier> suppliers, Map<String, Integer> counts) {
        this.skuCounts = counts;
        table.setItems(FXCollections.observableArrayList(suppliers));
    }

    public void fillForm(Supplier s) {
        selectedOriginalId = s.id();
        formModeLabel.setText("Editing " + s.id());
        idField.setText(s.id());
        nameField.setText(s.name());
        contactField.setText(s.contactName());
        emailField.setText(s.email());
        phoneField.setText(s.phone());
        leadTimeField.setText(String.valueOf(s.leadTimeDays()));
        addressField.setText(s.address());
        notesField.setText(s.notes());
        clearInlineError();
    }

    public void clearForm() {
        selectedOriginalId = null;
        formModeLabel.setText("New supplier");
        idField.clear();
        nameField.clear();
        contactField.clear();
        emailField.clear();
        phoneField.clear();
        leadTimeField.setText("7");
        addressField.clear();
        notesField.clear();
        table.getSelectionModel().clearSelection();
        clearInlineError();
    }

    public void showInlineError(String message) {
        inlineErrorLabel.setText(message);
        inlineErrorLabel.setVisible(true);
        inlineErrorLabel.setManaged(true);
    }

    public void clearInlineError() {
        inlineErrorLabel.setText("");
        inlineErrorLabel.setVisible(false);
        inlineErrorLabel.setManaged(false);
    }

    private VBox buildTableCard() {
        searchField.setPromptText("Search supplier ID, name, contact, or email");
        searchField.setPrefWidth(280);
        resetFilterButton.getStyleClass().add("btn-ghost");

        var toolbar = ResponsiveLayout.responsiveToolbar(searchField, resetFilterButton);

        table.getColumns().add(UiFormat.monoColumn("ID", 84, Supplier::id));
        table.getColumns().add(UiFormat.textColumn("Company name", 180, Supplier::name));
        table.getColumns().add(UiFormat.textColumn("Contact", 140, Supplier::contactName));
        table.getColumns().add(UiFormat.textColumn("Email", 190, Supplier::email));
        table.getColumns().add(UiFormat.monoColumn("Phone", 115, Supplier::phone));
        table.getColumns().add(UiFormat.numberColumn("Lead days", 80, s -> String.valueOf(s.leadTimeDays())));
        table.getColumns().add(UiFormat.numberColumn("SKUs", 60,
                s -> String.valueOf(skuCounts.getOrDefault(s.id(), 0))));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No suppliers found"));

        var card = new VBox(12, toolbar, table);
        card.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private VBox buildFormCard() {
        var title = new Label("Supplier details");
        title.getStyleClass().add("section-title");
        formModeLabel.getStyleClass().add("mono-tag");
        var header = new HBox(8, title, UiFormat.spacer(), formModeLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        inlineErrorLabel.getStyleClass().add("inline-error");
        inlineErrorLabel.setWrapText(true);
        clearInlineError();

        idField.setPromptText("SUP-05");
        nameField.setPromptText("Company name");
        contactField.setPromptText("Account manager");
        emailField.setPromptText("orders@vendor.com");
        phoneField.setPromptText("+1-555-0100");
        leadTimeField.setPromptText("7");
        addressField.setPromptText("Street and city");
        notesField.setPromptText("Delivery schedule or terms");

        addButton.getStyleClass().add("btn-primary");
        updateButton.getStyleClass().add("btn-accent");
        deleteButton.getStyleClass().add("btn-danger");
        clearButton.getStyleClass().add("btn-ghost");

        var buttons = new GridPane();
        buttons.setHgap(8);
        buttons.setVgap(8);
        buttons.add(addButton, 0, 0);
        buttons.add(updateButton, 1, 0);
        buttons.add(deleteButton, 0, 1);
        buttons.add(clearButton, 1, 1);
        for (var b : List.of(addButton, updateButton, deleteButton, clearButton)) {
            b.setMaxWidth(Double.MAX_VALUE);
            GridPane.setHgrow(b, Priority.ALWAYS);
        }

        var card = new VBox(8,
                header,
                inlineErrorLabel,
                UiFormat.fieldLabel("Supplier ID"), idField,
                UiFormat.fieldLabel("Company name"), nameField,
                UiFormat.fieldLabel("Contact person"), contactField,
                UiFormat.fieldLabel("Email"), emailField,
                UiFormat.fieldLabel("Phone"), phoneField,
                UiFormat.fieldLabel("Lead time (days)"), leadTimeField,
                UiFormat.fieldLabel("Address"), addressField,
                UiFormat.fieldLabel("Notes"), notesField,
                buttons
        );
        card.getStyleClass().add("card");
        return card;
    }
}
