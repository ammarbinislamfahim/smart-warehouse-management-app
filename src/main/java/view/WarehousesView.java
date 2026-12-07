package view;

import java.util.List;
import java.util.Map;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import model.Product;
import model.WarehouseLocation;

import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Warehouses & storage locations directory with capacity tracking and full CRUD.
 */
public class WarehousesView {
    private final ResponsiveSplitPane root;

    public final TextField searchField = new TextField();
    public final Button resetFilterButton = new Button("Reset");
    public final TableView<WarehouseLocation> table = new TableView<>();

    public final Label formModeLabel = new Label("New warehouse");
    public final Label inlineErrorLabel = new Label();
    public final TextField idField = new TextField();
    public final TextField nameField = new TextField();
    public final TextField managerField = new TextField();
    public final TextField addressField = new TextField();
    public final TextField capacityField = new TextField("2000");
    public final CheckBox activeBox = new CheckBox("Warehouse active for intake and dispatch");

    public final Button addButton = new Button("Add warehouse");
    public final Button updateButton = new Button("Save changes");
    public final Button deleteButton = new Button("Delete");
    public final Button clearButton = new Button("New / Clear");

    public final ComboBox<Product> transferProductBox = new ComboBox<>();
    public final ComboBox<WarehouseLocation> transferTargetBox = new ComboBox<>();
    public final TextField transferReasonField = new TextField();
    public final Button transferButton = new Button("Transfer SKU to hub");

    private Map<String, Integer> unitCounts = Map.of();
    private Map<String, Integer> skuCounts = Map.of();
    private String selectedOriginalId;

    public WarehousesView() {
        root = new ResponsiveSplitPane(buildTableCard(), buildFormCard(), 310);
    }

    public Node getRoot() {
        return root;
    }

    public String getSelectedOriginalId() {
        return selectedOriginalId;
    }

    public void setTransferOptions(List<Product> products, List<WarehouseLocation> warehouses) {
        transferProductBox.setItems(FXCollections.observableArrayList(products));
        transferTargetBox.setItems(FXCollections.observableArrayList(warehouses));
    }

    public void showWarehouses(
            List<WarehouseLocation> warehouses,
            Map<String, Integer> unitCounts,
            Map<String, Integer> skuCounts
    ) {
        this.unitCounts = unitCounts;
        this.skuCounts = skuCounts;
        table.setItems(FXCollections.observableArrayList(warehouses));
    }

    public void fillForm(WarehouseLocation w) {
        selectedOriginalId = w.id();
        formModeLabel.setText("Editing " + w.id());
        idField.setText(w.id());
        nameField.setText(w.name());
        managerField.setText(w.managerName());
        addressField.setText(w.address());
        capacityField.setText(String.valueOf(w.capacity()));
        activeBox.setSelected(w.active());
        clearInlineError();
    }

    public void clearForm() {
        selectedOriginalId = null;
        formModeLabel.setText("New warehouse");
        idField.clear();
        nameField.clear();
        managerField.clear();
        addressField.clear();
        capacityField.setText("2000");
        activeBox.setSelected(true);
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
        searchField.setPromptText("Search warehouse ID, name, or manager");
        searchField.setPrefWidth(270);
        resetFilterButton.getStyleClass().add("btn-ghost");

        var toolbar = ResponsiveLayout.responsiveToolbar(searchField, resetFilterButton);

        table.getColumns().add(UiFormat.monoColumn("Code", 90, WarehouseLocation::id));
        table.getColumns().add(UiFormat.textColumn("Facility name", 180, WarehouseLocation::name));
        table.getColumns().add(UiFormat.textColumn("Manager", 130, WarehouseLocation::managerName));
        table.getColumns().add(UiFormat.textColumn("Address", 200, WarehouseLocation::address));
        table.getColumns().add(UiFormat.numberColumn("SKUs", 60,
                w -> String.valueOf(skuCounts.getOrDefault(w.id(), 0))));
        table.getColumns().add(UiFormat.numberColumn("Stored", 75,
                w -> UiFormat.integer(unitCounts.getOrDefault(w.id(), 0))));
        table.getColumns().add(UiFormat.numberColumn("Capacity", 80,
                w -> UiFormat.integer(w.capacity())));
        table.getColumns().add(UiFormat.badgeColumn("Status", 95,
                w -> w.active() ? "Active" : "Inactive",
                w -> w.active() ? "tone-ok" : "tone-neutral"));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No warehouses configured"));

        var card = new VBox(12, toolbar, table);
        card.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private ScrollPane buildFormCard() {
        var title = new Label("Warehouse details");
        title.getStyleClass().add("section-title");
        formModeLabel.getStyleClass().add("mono-tag");
        var header = new HBox(8, title, UiFormat.spacer(), formModeLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        inlineErrorLabel.getStyleClass().add("inline-error");
        inlineErrorLabel.setWrapText(true);
        clearInlineError();

        idField.setPromptText("WH-EAST");
        nameField.setPromptText("East Logistics Center");
        managerField.setPromptText("Facility manager");
        addressField.setPromptText("Street address");
        capacityField.setPromptText("2000");
        activeBox.setSelected(true);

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

        var trTitle = new Label("Inter-warehouse transfer");
        trTitle.getStyleClass().add("section-title");
        UiFormat.configureProductCombo(transferProductBox);
        transferProductBox.setMaxWidth(Double.MAX_VALUE);
        transferTargetBox.setMaxWidth(Double.MAX_VALUE);
        transferReasonField.setPromptText("Rebalance capacity or cold-chain");
        transferButton.getStyleClass().add("btn-accent");
        transferButton.setMaxWidth(Double.MAX_VALUE);

        var card = new VBox(8,
                header,
                inlineErrorLabel,
                UiFormat.fieldLabel("Warehouse code"), idField,
                UiFormat.fieldLabel("Facility name"), nameField,
                UiFormat.fieldLabel("Manager"), managerField,
                UiFormat.fieldLabel("Address"), addressField,
                UiFormat.fieldLabel("Unit capacity"), capacityField,
                activeBox,
                buttons,
                new Separator(),
                trTitle,
                UiFormat.fieldLabel("Product SKU"), transferProductBox,
                UiFormat.fieldLabel("Destination hub"), transferTargetBox,
                UiFormat.fieldLabel("Reason"), transferReasonField,
                transferButton
        );
        card.setPadding(new Insets(16));
        var scroll = new ScrollPane(card);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("inspector-scroll");
        return scroll;
    }
}
