package controller;

import java.util.function.BiConsumer;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import model.DesktopSession;
import model.ProductModel;
import model.WarehouseLocation;
import model.WarehouseModel;
import view.WarehousesView;

/**
 * Controller for the Warehouses directory CRUD and inter-warehouse stock transfer workspace.
 */
public class WarehousesController {
    private final WarehouseModel model;
    private final ProductModel productModel;
    private final WarehousesView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    public WarehousesController(
            WarehouseModel model,
            ProductModel productModel,
            WarehousesView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.model = model;
        this.productModel = productModel;
        this.view = view;
        this.statusCallback = statusCallback;
        this.onDataChanged = onDataChanged;

        wireEvents();
    }

    private void wireEvents() {
        view.searchField.textProperty().addListener((obs, o, n) -> guarded(this::reload));
        view.resetFilterButton.setOnAction(e -> {
            view.searchField.clear();
            guarded(this::reload);
        });
        view.addButton.setOnAction(e -> guarded(this::addWarehouse));
        view.updateButton.setOnAction(e -> guarded(this::updateWarehouse));
        view.deleteButton.setOnAction(e -> guarded(this::deleteWarehouse));
        view.clearButton.setOnAction(e -> view.clearForm());
        view.transferButton.setOnAction(e -> guarded(this::transferStock));
        view.table.getSelectionModel().selectedItemProperty().addListener((obs, o, selected) -> {
            if (selected != null) {
                view.fillForm(selected);
            }
        });
    }

    public void reload() {
        String q = view.searchField.getText();
        var list = (q == null || q.isBlank()) ? model.getAll() : model.search(q);
        view.showWarehouses(list, model.getUnitsByWarehouse(), model.getSkuCountsByWarehouse());
        view.setTransferOptions(productModel.getAll(), model.getAll());
    }

    private void transferStock() {
        var product = view.transferProductBox.getValue();
        var dest = view.transferTargetBox.getValue();
        if (product == null) {
            throw new IllegalArgumentException("Select a SKU to transfer");
        }
        if (dest == null) {
            throw new IllegalArgumentException("Select a destination warehouse hub");
        }
        productModel.transferWarehouse(product.id(), dest.id(), view.transferReasonField.getText(),
                DesktopSession.operatorName());
        view.transferReasonField.clear();
        onDataChanged.run();
        statusCallback.accept("Transferred " + product.id() + " to " + dest.id(), false);
    }

    public void startNewWarehouse() {
        view.clearForm();
        view.idField.requestFocus();
    }

    private void addWarehouse() {
        var wh = readForm();
        if (model.exists(wh.id())) {
            throw new IllegalArgumentException("Warehouse code already exists: " + wh.id());
        }
        model.save(wh);
        view.clearForm();
        onDataChanged.run();
        statusCallback.accept("Added warehouse " + wh.id(), false);
    }

    private void updateWarehouse() {
        var wh = readForm();
        String original = view.getSelectedOriginalId() != null ? view.getSelectedOriginalId() : wh.id();
        if (!original.equals(wh.id())) {
            throw new IllegalArgumentException("Warehouse code cannot be changed during update");
        }
        if (!model.exists(wh.id())) {
            throw new IllegalArgumentException("Warehouse not found: " + wh.id());
        }
        model.save(wh);
        onDataChanged.run();
        statusCallback.accept("Updated warehouse " + wh.id(), false);
    }

    private void deleteWarehouse() {
        String id = view.getSelectedOriginalId() != null
                ? view.getSelectedOriginalId()
                : view.idField.getText().trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Select a warehouse first");
        }
        var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete warehouse '" + id + "'? Linked SKUs will remain in inventory unassigned.",
                ButtonType.YES, ButtonType.NO);
        if (view.getRoot().getScene() != null) {
            confirm.initOwner(view.getRoot().getScene().getWindow());
        }
        confirm.setHeaderText("Confirm warehouse deletion");
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }
        if (model.remove(id)) {
            view.clearForm();
            onDataChanged.run();
            statusCallback.accept("Removed warehouse " + id, false);
        } else {
            throw new IllegalArgumentException("Warehouse not found: " + id);
        }
    }

    private WarehouseLocation readForm() {
        int capacity = InventoryController.parseNonNegativeInt(view.capacityField.getText(), "Capacity");
        return new WarehouseLocation(
                view.idField.getText(),
                view.nameField.getText(),
                view.addressField.getText(),
                view.managerField.getText(),
                capacity,
                view.activeBox.isSelected()
        );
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
