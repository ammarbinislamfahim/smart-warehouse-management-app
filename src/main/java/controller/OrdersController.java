package controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import model.Order;
import model.Order.OrderStatus;
import model.Order.OrderType;
import model.OrderItem;
import model.OrderModel;
import model.DesktopSession;
import model.ProductModel;
import model.StockMovementModel;
import model.SupplierModel;
import model.WarehouseModel;
import view.OrderManifestDialog;
import view.OrdersView;
import view.UiFormat;

/**
 * Controller for inbound Purchase Orders and outbound Dispatch Orders.
 */
public class OrdersController {
    private final OrderModel orderModel;
    private final ProductModel productModel;
    private final SupplierModel supplierModel;
    private final WarehouseModel warehouseModel;
    private final StockMovementModel movementModel;
    private final OrdersView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    private final List<OrderItem> draftItems = new ArrayList<>();

    public OrdersController(
            OrderModel orderModel,
            ProductModel productModel,
            SupplierModel supplierModel,
            WarehouseModel warehouseModel,
            StockMovementModel movementModel,
            OrdersView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.orderModel = orderModel;
        this.productModel = productModel;
        this.supplierModel = supplierModel;
        this.warehouseModel = warehouseModel;
        this.movementModel = movementModel;
        this.view = view;
        this.statusCallback = statusCallback;
        this.onDataChanged = onDataChanged;

        wireEvents();
    }

    private void wireEvents() {
        view.searchField.textProperty().addListener((obs, o, n) -> guarded(this::refreshTable));
        view.typeFilter.setOnAction(e -> guarded(this::refreshTable));
        view.statusFilter.setOnAction(e -> guarded(this::refreshTable));
        view.resetFilterButton.setOnAction(e -> {
            view.searchField.clear();
            view.typeFilter.setValue("All types");
            view.statusFilter.setValue("All status");
            guarded(this::refreshTable);
        });

        view.ordersTable.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) ->
                view.showSelectedOrder(selected));

        view.supplierBox.setOnAction(e -> {
            var sup = view.supplierBox.getValue();
            if (sup != null && view.orderTypeBox.getValue() == OrderType.PURCHASE) {
                view.partnerField.setText(sup.name());
            }
        });

        view.lineProductBox.setOnAction(e -> {
            var prod = view.lineProductBox.getValue();
            if (prod != null) {
                var defaultPrice = view.orderTypeBox.getValue() == OrderType.PURCHASE
                        && prod.costPrice().compareTo(BigDecimal.ZERO) > 0
                        ? prod.costPrice()
                        : prod.price();
                view.linePriceField.setText(UiFormat.plainDecimal(defaultPrice));
            }
        });

        view.addLineButton.setOnAction(e -> guarded(this::addLineItem));
        view.removeLineButton.setOnAction(e -> removeSelectedDraftLine());
        view.saveOrderButton.setOnAction(e -> guarded(this::saveOrder));
        view.clearOrderButton.setOnAction(e -> startNewOrder());

        view.fulfillButton.setOnAction(e -> guarded(this::fulfillSelected));
        view.manifestButton.setOnAction(e -> guarded(this::openManifest));
        view.cancelButton.setOnAction(e -> guarded(this::cancelSelected));
        view.deleteButton.setOnAction(e -> guarded(this::deleteSelected));
    }

    private void openManifest() {
        var selected = view.ordersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            throw new IllegalArgumentException("Select an order to preview its printable manifest");
        }
        var owner = view.getRoot().getScene() == null ? null : view.getRoot().getScene().getWindow();
        boolean intact = movementModel.verifyLedgerIntegrity().valid();
        new OrderManifestDialog(owner, selected, intact).show();
    }

    public void reload() {
        view.setReferenceOptions(productModel.getAll(), supplierModel.getAll(), warehouseModel.getAll());
        refreshTable();
    }

    public void startNewOrder() {
        draftItems.clear();
        view.clearBuilder();
        view.showDraftItems(draftItems);
        view.orderIdField.requestFocus();
    }

    private void refreshTable() {
        OrderType type = switch (view.typeFilter.getValue()) {
            case "Inbound PO" -> OrderType.PURCHASE;
            case "Outbound Dispatch" -> OrderType.DISPATCH;
            default -> null;
        };
        OrderStatus status = switch (view.statusFilter.getValue()) {
            case "Pending" -> OrderStatus.PENDING;
            case "Completed" -> OrderStatus.COMPLETED;
            case "Cancelled" -> OrderStatus.CANCELLED;
            default -> null;
        };
        var orders = orderModel.filter(view.searchField.getText(), type, status);
        view.showOrders(orders);
        if (!orders.isEmpty()) {
            view.ordersTable.getSelectionModel().selectFirst();
        } else {
            view.showSelectedOrder(null);
        }
    }

    private void addLineItem() {
        var product = view.lineProductBox.getValue();
        if (product == null) {
            throw new IllegalArgumentException("Choose a product SKU for the line item");
        }
        int qty;
        try {
            qty = Integer.parseInt(view.lineQtyField.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Line item quantity must be a whole number");
        }
        var unitPrice = InventoryController.parseMoney(view.linePriceField.getText(), "Line unit price", false);

        draftItems.removeIf(item -> item.productId().equals(product.id()));
        draftItems.add(new OrderItem(0, view.orderIdField.getText().trim(), product.id(), product.name(), qty, unitPrice));
        view.showDraftItems(draftItems);
        view.lineQtyField.clear();
    }

    private void removeSelectedDraftLine() {
        var selected = view.draftItemsTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            draftItems.remove(selected);
            view.showDraftItems(draftItems);
        }
    }

    private void saveOrder() {
        String id = view.orderIdField.getText().trim();
        if (orderModel.exists(id)) {
            throw new IllegalArgumentException("Order ID already exists: " + id);
        }
        var type = view.orderTypeBox.getValue();
        var sup = view.supplierBox.getValue();
        var wh = view.warehouseBox.getValue();
        LocalDate orderDate = UiFormat.commitAndGetDate(view.orderDatePicker, "Order date");
        LocalDate expectedDate = UiFormat.commitAndGetDate(view.expectedDatePicker, "Expected date");

        var order = new Order(
                id,
                type,
                view.partnerField.getText(),
                (type == OrderType.PURCHASE && sup != null) ? sup.id() : null,
                wh == null ? null : wh.id(),
                OrderStatus.PENDING,
                orderDate,
                expectedDate,
                view.notesField.getText(),
                draftItems
        );
        orderModel.save(order);
        startNewOrder();
        onDataChanged.run();
        statusCallback.accept("Saved order " + order.id(), false);
    }

    private void fulfillSelected() {
        var selected = view.ordersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            throw new IllegalArgumentException("Select an order to fulfill");
        }
        var actionWord = selected.type() == OrderType.PURCHASE ? "Receive inbound items" : "Dispatch outbound items";
        var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                actionWord + " for order '" + selected.id() + "' and update inventory stock?",
                ButtonType.YES, ButtonType.NO);
        if (view.getRoot().getScene() != null) {
            confirm.initOwner(view.getRoot().getScene().getWindow());
        }
        confirm.setHeaderText("Confirm order fulfillment");
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }
        orderModel.fulfillOrder(selected.id(), DesktopSession.operatorName());
        onDataChanged.run();
        statusCallback.accept("Fulfilled order " + selected.id() + " and updated stock ledger", false);
    }

    private void cancelSelected() {
        var selected = view.ordersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            throw new IllegalArgumentException("Select an order to cancel");
        }
        orderModel.cancelOrder(selected.id());
        onDataChanged.run();
        statusCallback.accept("Cancelled order " + selected.id(), false);
    }

    private void deleteSelected() {
        var selected = view.ordersTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            throw new IllegalArgumentException("Select an order to delete");
        }
        var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete order '" + selected.id() + "' permanently?",
                ButtonType.YES, ButtonType.NO);
        if (view.getRoot().getScene() != null) {
            confirm.initOwner(view.getRoot().getScene().getWindow());
        }
        confirm.setHeaderText("Confirm order deletion");
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }
        if (orderModel.remove(selected.id())) {
            onDataChanged.run();
            statusCallback.accept("Deleted order " + selected.id(), false);
        }
    }

    private void guarded(Runnable action) {
        view.clearInlineError();
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            view.showInlineError(e.getMessage());
            statusCallback.accept(e.getMessage(), true);
        } catch (IllegalStateException e) {
            var cause = e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : "";
            String msg = "Database error: " + e.getMessage() + cause;
            view.showInlineError(msg);
            statusCallback.accept(msg, true);
        }
    }
}
