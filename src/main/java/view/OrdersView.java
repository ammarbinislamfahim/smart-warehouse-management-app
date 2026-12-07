package view;

import java.time.LocalDate;
import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import model.Order;
import model.Order.OrderStatus;
import model.Order.OrderType;
import model.OrderItem;
import model.Product;
import model.Supplier;
import model.WarehouseLocation;

import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Inbound Purchase Orders & Outbound Dispatch Orders workspace with line-item builder
 * and atomic fulfillment actions.
 */
public class OrdersView {
    private final ResponsiveSplitPane root;

    public final TextField searchField = new TextField();
    public final ComboBox<String> typeFilter = new ComboBox<>();
    public final ComboBox<String> statusFilter = new ComboBox<>();
    public final Button resetFilterButton = new Button("Reset");

    public final TableView<Order> ordersTable = new TableView<>();
    public final TableView<OrderItem> selectedItemsTable = new TableView<>();
    public final Label selectedOrderMeta = new Label("Select an order to view line items");

    public final Button fulfillButton = new Button("Fulfill order");
    public final Button manifestButton = new Button("Print manifest");
    public final Button cancelButton = new Button("Cancel order");
    public final Button deleteButton = new Button("Delete");

    public final Label formModeLabel = new Label("New order");
    public final Label inlineErrorLabel = new Label();
    public final TextField orderIdField = new TextField();
    public final ComboBox<OrderType> orderTypeBox = new ComboBox<>();
    public final ComboBox<Supplier> supplierBox = new ComboBox<>();
    public final TextField partnerField = new TextField();
    public final ComboBox<WarehouseLocation> warehouseBox = new ComboBox<>();
    public final DatePicker orderDatePicker = new DatePicker(LocalDate.now());
    public final DatePicker expectedDatePicker = new DatePicker(LocalDate.now().plusDays(3));
    public final TextField notesField = new TextField();

    public final ComboBox<Product> lineProductBox = new ComboBox<>();
    public final TextField lineQtyField = new TextField();
    public final TextField linePriceField = new TextField();
    public final Button addLineButton = new Button("Add line");
    public final Button removeLineButton = new Button("Remove line");
    public final TableView<OrderItem> draftItemsTable = new TableView<>();
    public final Label draftTotalLabel = new Label("Total: Tk 0.00");

    public final Button saveOrderButton = new Button("Save order");
    public final Button clearOrderButton = new Button("Clear");

    public OrdersView() {
        root = new ResponsiveSplitPane(buildOrdersPane(), buildOrderBuilderScroll(), 330);
    }

    public Node getRoot() {
        return root;
    }

    public void showOrders(List<Order> orders) {
        ordersTable.setItems(FXCollections.observableArrayList(orders));
    }

    public void showSelectedOrder(Order order) {
        if (order == null) {
            selectedOrderMeta.setText("Select an order to view line items");
            selectedItemsTable.setItems(FXCollections.observableArrayList());
            return;
        }
        selectedOrderMeta.setText(order.id() + " · " + order.type().label() + " · "
                + order.partnerName() + " · Total " + UiFormat.money(order.totalAmount()));
        selectedItemsTable.setItems(FXCollections.observableArrayList(order.items()));
    }

    public void showDraftItems(List<OrderItem> items) {
        draftItemsTable.setItems(FXCollections.observableArrayList(items));
        var total = items.stream()
                .map(OrderItem::lineTotal)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        draftTotalLabel.setText("Total: " + UiFormat.money(total));
    }

    public void setReferenceOptions(List<Product> products, List<Supplier> suppliers, List<WarehouseLocation> warehouses) {
        lineProductBox.setItems(FXCollections.observableArrayList(products));
        var supList = new java.util.ArrayList<Supplier>();
        supList.add(null);
        supList.addAll(suppliers);
        supplierBox.setItems(FXCollections.observableArrayList(supList));

        var whList = new java.util.ArrayList<WarehouseLocation>();
        whList.add(null);
        whList.addAll(warehouses);
        warehouseBox.setItems(FXCollections.observableArrayList(whList));
    }

    public void clearBuilder() {
        formModeLabel.setText("New order");
        orderIdField.clear();
        orderTypeBox.setValue(OrderType.PURCHASE);
        supplierBox.setValue(null);
        partnerField.clear();
        warehouseBox.setValue(null);
        orderDatePicker.setValue(LocalDate.now());
        expectedDatePicker.setValue(LocalDate.now().plusDays(3));
        notesField.clear();
        lineProductBox.setValue(null);
        lineQtyField.clear();
        linePriceField.clear();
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

    private VBox buildOrdersPane() {
        searchField.setPromptText("Search order ID, partner, or notes");
        searchField.setPrefWidth(230);

        typeFilter.setItems(FXCollections.observableArrayList("All types", "Inbound PO", "Outbound Dispatch"));
        typeFilter.setValue("All types");
        statusFilter.setItems(FXCollections.observableArrayList("All status", "Pending", "Completed", "Cancelled"));
        statusFilter.setValue("All status");
        resetFilterButton.getStyleClass().add("btn-ghost");

        var toolbar = ResponsiveLayout.responsiveToolbar(
                searchField, typeFilter, statusFilter, resetFilterButton);

        ordersTable.getColumns().add(UiFormat.monoColumn("Order ID", 105, Order::id));
        ordersTable.getColumns().add(UiFormat.badgeColumn("Type", 125, o -> o.type().label(),
                o -> o.type() == OrderType.PURCHASE ? "tone-ok" : "tone-neutral"));
        ordersTable.getColumns().add(UiFormat.textColumn("Partner / Supplier", 170, Order::partnerName));
        ordersTable.getColumns().add(UiFormat.monoColumn("Warehouse", 90,
                o -> o.warehouseId() == null ? "-" : o.warehouseId()));
        ordersTable.getColumns().add(UiFormat.monoColumn("Expected", 92, o -> o.expectedDate().toString()));
        ordersTable.getColumns().add(UiFormat.numberColumn("Units", 64, o -> String.valueOf(o.totalUnits())));
        ordersTable.getColumns().add(UiFormat.numberColumn("Total", 92, o -> UiFormat.money(o.totalAmount())));
        ordersTable.getColumns().add(UiFormat.badgeColumn("Status", 105, o -> o.status().label(),
                o -> switch (o.status()) {
                    case PENDING -> "tone-warn";
                    case COMPLETED -> "tone-ok";
                    case CANCELLED -> "tone-danger";
                }));
        ordersTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ordersTable.setPlaceholder(new Label("No warehouse orders match this filter"));

        var ordersCard = new VBox(12, toolbar, ordersTable);
        ordersCard.getStyleClass().add("card");
        VBox.setVgrow(ordersTable, Priority.ALWAYS);
        VBox.setVgrow(ordersCard, Priority.ALWAYS);

        var itemsTitle = new Label("Order line items");
        itemsTitle.getStyleClass().add("section-title");
        selectedOrderMeta.getStyleClass().add("section-subtitle");

        fulfillButton.getStyleClass().add("btn-accent");
        manifestButton.getStyleClass().add("btn-ghost");
        cancelButton.getStyleClass().add("btn-ghost");
        deleteButton.getStyleClass().add("btn-danger");

        var itemsHeader = ResponsiveLayout.responsiveToolbar(
                new VBox(2, itemsTitle, selectedOrderMeta),
                fulfillButton, manifestButton, cancelButton, deleteButton);

        selectedItemsTable.getColumns().add(UiFormat.monoColumn("SKU", 85, OrderItem::productId));
        selectedItemsTable.getColumns().add(UiFormat.textColumn("Product", 180, OrderItem::productName));
        selectedItemsTable.getColumns().add(UiFormat.numberColumn("Qty", 70, i -> String.valueOf(i.quantity())));
        selectedItemsTable.getColumns().add(UiFormat.numberColumn("Unit price", 90, i -> UiFormat.money(i.unitPrice())));
        selectedItemsTable.getColumns().add(UiFormat.numberColumn("Line total", 95, i -> UiFormat.money(i.lineTotal())));
        selectedItemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        selectedItemsTable.setPlaceholder(new Label("No line items selected"));
        selectedItemsTable.setPrefHeight(175);

        var itemsCard = new VBox(10, itemsHeader, selectedItemsTable);
        itemsCard.getStyleClass().add("card");

        var col = new VBox(16, ordersCard, itemsCard);
        HBox.setHgrow(col, Priority.ALWAYS);
        return col;
    }

    private ScrollPane buildOrderBuilderScroll() {
        var heading = new Label("Order builder");
        heading.getStyleClass().add("section-title");
        formModeLabel.getStyleClass().add("mono-tag");
        var header = new HBox(8, heading, UiFormat.spacer(), formModeLabel);
        header.setAlignment(Pos.CENTER_LEFT);

        inlineErrorLabel.getStyleClass().add("inline-error");
        inlineErrorLabel.setWrapText(true);
        clearInlineError();

        orderIdField.setPromptText("PO-2026-103 or SO-2026-203");
        orderTypeBox.setItems(FXCollections.observableArrayList(OrderType.values()));
        orderTypeBox.setValue(OrderType.PURCHASE);
        orderTypeBox.setMaxWidth(Double.MAX_VALUE);
        supplierBox.setMaxWidth(Double.MAX_VALUE);
        partnerField.setPromptText("Supplier or customer name");
        warehouseBox.setMaxWidth(Double.MAX_VALUE);
        orderDatePicker.setMaxWidth(Double.MAX_VALUE);
        expectedDatePicker.setMaxWidth(Double.MAX_VALUE);
        notesField.setPromptText("Delivery instructions");

        var dates = new GridPane();
        dates.setHgap(8);
        dates.setVgap(4);
        dates.add(UiFormat.fieldLabel("Order date"), 0, 0);
        dates.add(UiFormat.fieldLabel("Expected date"), 1, 0);
        dates.add(orderDatePicker, 0, 1);
        dates.add(expectedDatePicker, 1, 1);
        GridPane.setHgrow(orderDatePicker, Priority.ALWAYS);
        GridPane.setHgrow(expectedDatePicker, Priority.ALWAYS);

        var lineTitle = new Label("Line items");
        lineTitle.getStyleClass().add("section-title");
        UiFormat.configureProductCombo(lineProductBox);
        lineProductBox.setMaxWidth(Double.MAX_VALUE);
        lineQtyField.setPromptText("Qty");
        linePriceField.setPromptText("Unit price");

        var lineInputs = new GridPane();
        lineInputs.setHgap(8);
        lineInputs.setVgap(4);
        lineInputs.add(UiFormat.fieldLabel("Qty"), 0, 0);
        lineInputs.add(UiFormat.fieldLabel("Unit price"), 1, 0);
        lineInputs.add(lineQtyField, 0, 1);
        lineInputs.add(linePriceField, 1, 1);
        GridPane.setHgrow(lineQtyField, Priority.ALWAYS);
        GridPane.setHgrow(linePriceField, Priority.ALWAYS);

        addLineButton.getStyleClass().add("btn-ghost");
        removeLineButton.getStyleClass().add("btn-ghost");
        addLineButton.setMaxWidth(Double.MAX_VALUE);
        removeLineButton.setMaxWidth(Double.MAX_VALUE);
        var lineButtons = new HBox(8, addLineButton, removeLineButton);
        HBox.setHgrow(addLineButton, Priority.ALWAYS);
        HBox.setHgrow(removeLineButton, Priority.ALWAYS);

        draftItemsTable.getColumns().add(UiFormat.monoColumn("SKU", 68, OrderItem::productId));
        draftItemsTable.getColumns().add(UiFormat.numberColumn("Qty", 46, i -> String.valueOf(i.quantity())));
        draftItemsTable.getColumns().add(UiFormat.numberColumn("Total", 78, i -> UiFormat.money(i.lineTotal())));
        draftItemsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        draftItemsTable.setPlaceholder(new Label("Add SKUs to this order"));
        draftItemsTable.setPrefHeight(130);

        draftTotalLabel.getStyleClass().add("section-title");
        saveOrderButton.getStyleClass().add("btn-primary");
        clearOrderButton.getStyleClass().add("btn-ghost");
        saveOrderButton.setMaxWidth(Double.MAX_VALUE);
        clearOrderButton.setMaxWidth(Double.MAX_VALUE);
        var submitRow = new HBox(8, saveOrderButton, clearOrderButton);
        HBox.setHgrow(saveOrderButton, Priority.ALWAYS);
        HBox.setHgrow(clearOrderButton, Priority.ALWAYS);

        var form = new VBox(8,
                header,
                inlineErrorLabel,
                UiFormat.fieldLabel("Order ID"), orderIdField,
                UiFormat.fieldLabel("Order type"), orderTypeBox,
                UiFormat.fieldLabel("Supplier (for inbound PO)"), supplierBox,
                UiFormat.fieldLabel("Partner / recipient"), partnerField,
                UiFormat.fieldLabel("Target warehouse"), warehouseBox,
                dates,
                UiFormat.fieldLabel("Notes"), notesField,
                new Separator(),
                lineTitle,
                UiFormat.fieldLabel("Product SKU"), lineProductBox,
                lineInputs,
                lineButtons,
                draftItemsTable,
                draftTotalLabel,
                submitRow
        );
        form.setPadding(new Insets(16));

        var scroll = new ScrollPane(form);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("inspector-scroll");
        return scroll;
    }
}
