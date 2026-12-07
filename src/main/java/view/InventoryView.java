package view;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.stage.Modality;
import javafx.stage.Stage;
import model.Product;
import model.StockMovement.MovementType;
import model.Supplier;
import model.WarehouseLocation;

import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Full Inventory workspace: responsive multi-filter toolbar, tabular SKU grid,
 * CRUD inspector, and inline atomic stock adjustment panel.
 */
public class InventoryView {
    private final ResponsiveSplitPane root;

    public final TextField searchField = new TextField();
    public final ComboBox<String> categoryFilter = new ComboBox<>();
    public final ComboBox<String> warehouseFilter = new ComboBox<>();
    public final ComboBox<String> healthFilter = new ComboBox<>();
    public final Button resetFilterButton = new Button("Reset");
    public final Button exportButton = new Button("Export CSV");
    public final HBox fuzzyHintBar = new HBox(8);
    public final Label fuzzyPromptLabel = new Label("Did you mean:");
    public final Button fuzzySuggestionButton = new Button();

    public final TableView<Product> table = new TableView<>();

    public final Label formModeLabel = new Label("New SKU");
    public final Label inlineErrorLabel = new Label();

    public final TextField idField = new TextField();
    public final TextField nameField = new TextField();
    public final ComboBox<String> categoryField = new ComboBox<>();
    public final ComboBox<Supplier> supplierField = new ComboBox<>();
    public final ComboBox<WarehouseLocation> warehouseField = new ComboBox<>();
    public final TextField binField = new TextField();
    public final DatePicker makingPicker = new DatePicker();
    public final DatePicker expiryPicker = new DatePicker();
    public final TextField costPriceField = new TextField();
    public final TextField priceField = new TextField();
    public final TextField quantityField = new TextField();
    public final TextField reorderField = new TextField();
    public final TextField unitField = new TextField();

    public final Button addButton = new Button("Add SKU");
    public final Button updateButton = new Button("Save changes");
    public final Button deleteButton = new Button("Delete");
    public final Button clearButton = new Button("New / Clear");
    public final Button labelButton = new Button("Print SKU label");

    public final ComboBox<MovementType> adjustTypeBox = new ComboBox<>();
    public final TextField adjustQtyField = new TextField();
    public final TextField adjustRefField = new TextField();
    public final Button applyAdjustButton = new Button("Apply stock move");

    private String selectedOriginalId;

    public InventoryView() {
        root = new ResponsiveSplitPane(buildMainTableCard(), buildInspectorScroll(), 320);
    }

    public Node getRoot() {
        return root;
    }

    public String getSelectedOriginalId() {
        return selectedOriginalId;
    }

    public void showProducts(List<Product> products) {
        table.setItems(FXCollections.observableArrayList(products));
    }

    public void setReferenceOptions(List<String> categories, List<Supplier> suppliers, List<WarehouseLocation> warehouses) {
        String selectedCatFilter = categoryFilter.getValue();
        var catChoices = new java.util.ArrayList<String>();
        catChoices.add("All categories");
        catChoices.addAll(categories);
        categoryFilter.setItems(FXCollections.observableArrayList(catChoices));
        categoryFilter.setValue(selectedCatFilter != null && catChoices.contains(selectedCatFilter)
                ? selectedCatFilter : "All categories");

        var editableCats = new java.util.ArrayList<>(List.of(
                "Dairy & Chilled", "Bakery", "Beverages", "Dry Goods", "Oils & Pantry",
                "Confectionery", "Frozen Foods", "Packaging", "General"
        ));
        for (var c : categories) {
            if (!editableCats.contains(c)) {
                editableCats.add(c);
            }
        }
        categoryField.setItems(FXCollections.observableArrayList(editableCats));

        String selectedWhFilter = warehouseFilter.getValue();
        var whChoices = new java.util.ArrayList<String>();
        whChoices.add("All warehouses");
        for (var w : warehouses) {
            whChoices.add(w.id());
        }
        warehouseFilter.setItems(FXCollections.observableArrayList(whChoices));
        warehouseFilter.setValue(selectedWhFilter != null && whChoices.contains(selectedWhFilter)
                ? selectedWhFilter : "All warehouses");

        var supItems = new java.util.ArrayList<Supplier>();
        supItems.add(null);
        supItems.addAll(suppliers);
        supplierField.setItems(FXCollections.observableArrayList(supItems));

        var whItems = new java.util.ArrayList<WarehouseLocation>();
        whItems.add(null);
        whItems.addAll(warehouses);
        warehouseField.setItems(FXCollections.observableArrayList(whItems));
    }

    public void fillForm(Product p) {
        selectedOriginalId = p.id();
        formModeLabel.setText("Editing " + p.id());
        idField.setText(p.id());
        nameField.setText(p.name());
        categoryField.setValue(p.category());
        binField.setText(p.binLocation());
        makingPicker.setValue(p.makingDate());
        expiryPicker.setValue(p.expiryDate());
        costPriceField.setText(UiFormat.plainDecimal(p.costPrice()));
        priceField.setText(UiFormat.plainDecimal(p.price()));
        quantityField.setText(String.valueOf(p.quantity()));
        reorderField.setText(String.valueOf(p.reorderLevel()));
        unitField.setText(p.unit());

        supplierField.setValue(supplierField.getItems().stream()
                .filter(s -> s != null && s.id().equals(p.supplierId()))
                .findFirst().orElse(null));
        warehouseField.setValue(warehouseField.getItems().stream()
                .filter(w -> w != null && w.id().equals(p.warehouseId()))
                .findFirst().orElse(null));

        clearInlineError();
    }

    public void clearForm() {
        selectedOriginalId = null;
        formModeLabel.setText("New SKU");
        idField.clear();
        nameField.clear();
        categoryField.setValue("General");
        supplierField.setValue(null);
        warehouseField.setValue(null);
        binField.setText("A-01-01");
        makingPicker.setValue(null);
        makingPicker.getEditor().clear();
        expiryPicker.setValue(null);
        expiryPicker.getEditor().clear();
        costPriceField.setText("0.00");
        priceField.clear();
        quantityField.clear();
        reorderField.setText("10");
        unitField.setText("pcs");
        adjustQtyField.clear();
        adjustRefField.clear();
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

    public void showFuzzySuggestion(Product suggestion) {
        fuzzySuggestionButton.setText(suggestion.name() + " (" + suggestion.id() + ")");
        fuzzySuggestionButton.setUserData(suggestion);
        fuzzyHintBar.setVisible(true);
        fuzzyHintBar.setManaged(true);
    }

    public void hideFuzzySuggestion() {
        fuzzyHintBar.setVisible(false);
        fuzzyHintBar.setManaged(false);
    }

    public void showBarcodeLabelModal(Product p) {
        var canvas = new Canvas(380, 210);
        var g = canvas.getGraphicsContext2D();
        g.setFill(Color.WHITE);
        g.fillRect(0, 0, 380, 210);
        g.setStroke(Color.web("#0f172a"));
        g.setLineWidth(1.5);
        g.strokeRoundRect(8, 8, 364, 194, 8, 8);

        g.setFill(Color.web("#0f172a"));
        g.setFont(Font.font("JetBrains Mono", 13));
        g.fillText(p.id() + "   ·   BIN " + p.binLocation(), 22, 34);
        g.setFont(Font.font("Inter", 14));
        g.fillText(p.name(), 22, 56);
        g.setFill(Color.web("#475569"));
        g.setFont(Font.font("JetBrains Mono", 11));
        g.fillText("EXP: " + p.expiryDate() + "   PRICE: " + UiFormat.money(p.price()), 22, 76);

        // Deterministic barcode stripes derived from SKU characters
        double x = 22;
        String payload = p.id() + "-" + p.binLocation();
        g.setFill(Color.web("#0f172a"));
        for (int i = 0; i < payload.length() && x < 346; i++) {
            int code = payload.charAt(i);
            for (int b = 0; b < 6 && x < 346; b++) {
                boolean bar = ((code >> b) & 1) == 1 || b % 2 == 0;
                double bw = ((code + b) % 3 == 0) ? 3.5 : 2.0;
                if (bar) {
                    g.fillRect(x, 94, bw, 74);
                }
                x += bw + 1.8;
            }
        }
        g.setFont(Font.font("JetBrains Mono", 11));
        g.fillText("* " + p.id() + " / " + (p.warehouseId() == null ? "MAIN" : p.warehouseId()) + " *", 22, 186);

        var dialog = new Stage();
        if (root.getScene() != null && root.getScene().getWindow() != null) {
            dialog.initOwner(root.getScene().getWindow());
        }
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Warehouse Bin Label · " + p.id());

        var closeBtn = new Button("Close");
        closeBtn.getStyleClass().add("btn-ghost");
        closeBtn.setOnAction(e -> dialog.close());
        var footer = new HBox(UiFormat.spacer(), closeBtn);

        var rootBox = new VBox(10, canvas, footer);
        rootBox.setPadding(new Insets(12));
        rootBox.setStyle("-fx-background-color: #f6f7f9;");
        var scene = new Scene(rootBox);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                dialog.close();
            }
        });
        var css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        dialog.setScene(scene);
        dialog.setResizable(false);
        dialog.show();
        dialog.toFront();
    }

    private VBox buildMainTableCard() {
        searchField.setPromptText("Search SKU, name, category, or bin");
        searchField.setPrefWidth(220);

        categoryFilter.setPrefWidth(145);
        warehouseFilter.setPrefWidth(140);
        healthFilter.setItems(FXCollections.observableArrayList(
                "All status", "In stock", "Low stock", "Out of stock", "Expiring soon", "Expired"
        ));
        healthFilter.setValue("All status");
        healthFilter.setPrefWidth(130);

        resetFilterButton.getStyleClass().add("btn-ghost");
        exportButton.getStyleClass().add("btn-ghost");

        var toolbar = ResponsiveLayout.responsiveToolbar(
                searchField, categoryFilter, warehouseFilter, healthFilter,
                resetFilterButton, exportButton);

        fuzzyPromptLabel.getStyleClass().add("section-subtitle");
        fuzzySuggestionButton.getStyleClass().add("btn-inline");
        fuzzyHintBar.getChildren().addAll(fuzzyPromptLabel, fuzzySuggestionButton);
        fuzzyHintBar.setAlignment(Pos.CENTER_LEFT);
        hideFuzzySuggestion();

        table.getColumns().add(UiFormat.monoColumn("SKU", 72, Product::id));
        table.getColumns().add(UiFormat.textColumn("Product name", 160, Product::name));
        table.getColumns().add(UiFormat.textColumn("Category", 110, Product::category));
        table.getColumns().add(UiFormat.monoColumn("Bin", 78, Product::binLocation));
        table.getColumns().add(UiFormat.numberColumn("Qty", 64, p -> p.quantity() + " " + p.unit()));
        table.getColumns().add(UiFormat.numberColumn("Unit price", 82, p -> UiFormat.money(p.price())));
        table.getColumns().add(UiFormat.numberColumn("Stock value", 92, p -> UiFormat.money(p.stockValue())));
        table.getColumns().add(UiFormat.monoColumn("Expiry", 92, p -> p.expiryDate().toString()));
        table.getColumns().add(UiFormat.badgeColumn("Expiry status", 118, Product::status,
                p -> p.isExpired() ? "tone-danger" : (p.isExpiringSoon() ? "tone-warn" : "tone-ok")));
        table.getColumns().add(UiFormat.badgeColumn("Stock", 104, Product::stockHealth,
                p -> p.isOutOfStock() ? "tone-danger" : (p.isLowStock() ? "tone-warn" : "tone-ok")));

        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No matching products in inventory"));

        table.setRowFactory(tv -> new TableRow<>() {
            @Override
            protected void updateItem(Product product, boolean empty) {
                super.updateItem(product, empty);
                getStyleClass().removeAll("row-expired", "row-expiring");
                if (product != null && !empty) {
                    if (product.isExpired()) {
                        getStyleClass().add("row-expired");
                    } else if (product.isExpiringSoon()) {
                        getStyleClass().add("row-expiring");
                    }
                }
            }
        });

        var card = new VBox(10, toolbar, fuzzyHintBar, table);
        card.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private ScrollPane buildInspectorScroll() {
        var heading = new Label("SKU inspector");
        heading.getStyleClass().add("section-title");
        formModeLabel.getStyleClass().add("mono-tag");
        var headerRow = new HBox(8, heading, UiFormat.spacer(), formModeLabel);
        headerRow.setAlignment(Pos.CENTER_LEFT);

        inlineErrorLabel.getStyleClass().add("inline-error");
        inlineErrorLabel.setWrapText(true);
        clearInlineError();

        idField.setPromptText("P016");
        nameField.setPromptText("Product name");
        categoryField.setEditable(true);
        categoryField.setMaxWidth(Double.MAX_VALUE);
        supplierField.setMaxWidth(Double.MAX_VALUE);
        warehouseField.setMaxWidth(Double.MAX_VALUE);
        binField.setPromptText("A-01-01");
        makingPicker.setPromptText("YYYY-MM-DD");
        expiryPicker.setPromptText("YYYY-MM-DD");
        makingPicker.setMaxWidth(Double.MAX_VALUE);
        expiryPicker.setMaxWidth(Double.MAX_VALUE);
        costPriceField.setPromptText("0.00");
        priceField.setPromptText("0.00");
        quantityField.setPromptText("0");
        reorderField.setPromptText("10");
        unitField.setPromptText("pcs");

        var dateGrid = new GridPane();
        dateGrid.setHgap(8);
        dateGrid.setVgap(4);
        dateGrid.add(UiFormat.fieldLabel("Making date"), 0, 0);
        dateGrid.add(UiFormat.fieldLabel("Expiry date"), 1, 0);
        dateGrid.add(makingPicker, 0, 1);
        dateGrid.add(expiryPicker, 1, 1);
        GridPane.setHgrow(makingPicker, Priority.ALWAYS);
        GridPane.setHgrow(expiryPicker, Priority.ALWAYS);

        var priceGrid = new GridPane();
        priceGrid.setHgap(8);
        priceGrid.setVgap(4);
        priceGrid.add(UiFormat.fieldLabel("Cost price"), 0, 0);
        priceGrid.add(UiFormat.fieldLabel("Unit price"), 1, 0);
        priceGrid.add(costPriceField, 0, 1);
        priceGrid.add(priceField, 1, 1);
        GridPane.setHgrow(costPriceField, Priority.ALWAYS);
        GridPane.setHgrow(priceField, Priority.ALWAYS);

        var stockGrid = new GridPane();
        stockGrid.setHgap(8);
        stockGrid.setVgap(4);
        stockGrid.add(UiFormat.fieldLabel("Qty"), 0, 0);
        stockGrid.add(UiFormat.fieldLabel("Reorder"), 1, 0);
        stockGrid.add(UiFormat.fieldLabel("Unit"), 2, 0);
        stockGrid.add(quantityField, 0, 1);
        stockGrid.add(reorderField, 1, 1);
        stockGrid.add(unitField, 2, 1);
        GridPane.setHgrow(quantityField, Priority.ALWAYS);
        GridPane.setHgrow(reorderField, Priority.ALWAYS);
        GridPane.setHgrow(unitField, Priority.ALWAYS);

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

        var adjustTitle = new Label("Quick stock move");
        adjustTitle.getStyleClass().add("section-title");
        adjustTypeBox.setItems(FXCollections.observableArrayList(MovementType.values()));
        adjustTypeBox.setValue(MovementType.RECEIPT);
        adjustTypeBox.setMaxWidth(Double.MAX_VALUE);
        adjustQtyField.setPromptText("Quantity or +/- delta");
        adjustRefField.setPromptText("Reference (e.g. PO-105)");
        applyAdjustButton.getStyleClass().add("btn-accent");
        applyAdjustButton.setMaxWidth(Double.MAX_VALUE);
        labelButton.getStyleClass().add("btn-ghost");
        labelButton.setMaxWidth(Double.MAX_VALUE);

        var form = new VBox(8,
                headerRow,
                inlineErrorLabel,
                UiFormat.fieldLabel("Product ID (SKU)"), idField,
                UiFormat.fieldLabel("Product name"), nameField,
                UiFormat.fieldLabel("Category"), categoryField,
                UiFormat.fieldLabel("Warehouse"), warehouseField,
                UiFormat.fieldLabel("Supplier"), supplierField,
                UiFormat.fieldLabel("Bin location"), binField,
                dateGrid,
                priceGrid,
                stockGrid,
                buttons,
                labelButton,
                new Separator(),
                adjustTitle,
                UiFormat.fieldLabel("Movement type"), adjustTypeBox,
                UiFormat.fieldLabel("Quantity"), adjustQtyField,
                UiFormat.fieldLabel("Reference"), adjustRefField,
                applyAdjustButton
        );
        form.setPadding(new Insets(16));

        var scroll = new ScrollPane(form);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("inspector-scroll");
        return scroll;
    }
}
