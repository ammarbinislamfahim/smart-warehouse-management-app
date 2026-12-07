package view;

import java.time.format.DateTimeFormatter;
import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import model.Product;
import model.StockMovement;
import model.StockMovement.MovementType;

import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Full Stock Ledger workspace: searchable audit log and manual stock movement form.
 */
public class MovementsView {
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final ResponsiveSplitPane root;

    public final TextField searchField = new TextField();
    public final ComboBox<String> typeFilter = new ComboBox<>();
    public final Button resetFilterButton = new Button("Reset");
    public final Button verifyChainButton = new Button("Verify SHA-256 chain");
    public final Button exportButton = new Button("Export CSV");
    public final Label integrityBadge = new Label("Chain status: unverified");

    public final TableView<StockMovement> table = new TableView<>();

    public final Label inlineErrorLabel = new Label();
    public final ComboBox<Product> productBox = new ComboBox<>();
    public final ComboBox<MovementType> typeBox = new ComboBox<>();
    public final TextField amountField = new TextField();
    public final TextField referenceField = new TextField();
    public final TextField reasonField = new TextField();
    public final TextField operatorField = new TextField("Operations");
    public final Button recordButton = new Button("Record movement");

    public MovementsView() {
        root = new ResponsiveSplitPane(buildTableCard(), buildFormCard(), 310);
    }

    public Node getRoot() {
        return root;
    }

    public void showMovements(List<StockMovement> movements) {
        table.setItems(FXCollections.observableArrayList(movements));
    }

    public void setProductOptions(List<Product> products) {
        productBox.setItems(FXCollections.observableArrayList(products));
    }

    public void clearForm() {
        amountField.clear();
        referenceField.clear();
        reasonField.clear();
        clearInlineError();
    }

    public void setIntegrityStatus(boolean valid, String message) {
        integrityBadge.setText(message);
        integrityBadge.setStyle(valid
                ? "-fx-background-color: #ecfdf5; -fx-text-fill: #047857; -fx-border-color: #a7f3d0;"
                : "-fx-background-color: #fef2f2; -fx-text-fill: #b91c1c; -fx-border-color: #fecaca;");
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
        searchField.setPromptText("Search SKU, product, reference, or reason");
        searchField.setPrefWidth(260);

        var filterItems = new java.util.ArrayList<String>();
        filterItems.add("All types");
        for (var t : MovementType.values()) {
            filterItems.add(t.label());
        }
        typeFilter.setItems(FXCollections.observableArrayList(filterItems));
        typeFilter.setValue("All types");

        resetFilterButton.getStyleClass().add("btn-ghost");
        verifyChainButton.getStyleClass().add("btn-accent");
        exportButton.getStyleClass().add("btn-ghost");
        integrityBadge.getStyleClass().add("mono-tag");

        var toolbar = ResponsiveLayout.responsiveToolbar(
                searchField, typeFilter, resetFilterButton,
                integrityBadge, verifyChainButton, exportButton);

        table.getColumns().add(UiFormat.monoColumn("Timestamp", 130,
                m -> m.createdAt() == null ? "-" : TS_FMT.format(m.createdAt())));
        table.getColumns().add(UiFormat.monoColumn("SKU", 76, StockMovement::productId));
        table.getColumns().add(UiFormat.textColumn("Product", 150, StockMovement::productName));
        table.getColumns().add(UiFormat.badgeColumn("Type", 128,
                m -> m.type().label(),
                m -> switch (m.type()) {
                    case RECEIPT, RETURN -> "tone-ok";
                    case DISPATCH, TRANSFER -> "tone-neutral";
                    case ADJUSTMENT -> "tone-warn";
                    case EXPIRED_WRITEOFF -> "tone-danger";
                }));
        table.getColumns().add(UiFormat.numberColumn("Delta", 68, StockMovement::formattedDelta));
        table.getColumns().add(UiFormat.numberColumn("Before", 64, m -> String.valueOf(m.quantityBefore())));
        table.getColumns().add(UiFormat.numberColumn("After", 64, m -> String.valueOf(m.quantityAfter())));
        table.getColumns().add(UiFormat.monoColumn("Reference", 104,
                m -> m.referenceNo().isEmpty() ? "-" : m.referenceNo()));
        table.getColumns().add(UiFormat.textColumn("Reason", 180, StockMovement::reason));
        table.getColumns().add(UiFormat.textColumn("Operator", 95, StockMovement::createdBy));
        table.getColumns().add(UiFormat.monoColumn("SHA-256", 90, StockMovement::shortHash));

        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("No stock movements found"));

        var card = new VBox(12, toolbar, table);
        card.getStyleClass().add("card");
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private VBox buildFormCard() {
        var title = new Label("Record stock movement");
        title.getStyleClass().add("section-title");
        var subtitle = new Label("Updates inventory and appends an audit entry atomically");
        subtitle.getStyleClass().add("section-subtitle");
        subtitle.setWrapText(true);

        inlineErrorLabel.getStyleClass().add("inline-error");
        inlineErrorLabel.setWrapText(true);
        clearInlineError();

        UiFormat.configureProductCombo(productBox);
        productBox.setMaxWidth(Double.MAX_VALUE);
        typeBox.setItems(FXCollections.observableArrayList(MovementType.values()));
        typeBox.setValue(MovementType.RECEIPT);
        typeBox.setMaxWidth(Double.MAX_VALUE);

        amountField.setPromptText("Positive qty (or +/- for Adjustment)");
        referenceField.setPromptText("PO-2026-105 or ADJ-01");
        reasonField.setPromptText("Cycle count, damage, intake");
        recordButton.getStyleClass().add("btn-primary");
        recordButton.setMaxWidth(Double.MAX_VALUE);

        var card = new VBox(8,
                new VBox(2, title, subtitle),
                inlineErrorLabel,
                UiFormat.fieldLabel("Product SKU"), productBox,
                UiFormat.fieldLabel("Movement type"), typeBox,
                UiFormat.fieldLabel("Quantity / delta"), amountField,
                UiFormat.fieldLabel("Reference number"), referenceField,
                UiFormat.fieldLabel("Reason"), reasonField,
                UiFormat.fieldLabel("Operator"), operatorField,
                recordButton
        );
        card.getStyleClass().add("card");
        return card;
    }
}
