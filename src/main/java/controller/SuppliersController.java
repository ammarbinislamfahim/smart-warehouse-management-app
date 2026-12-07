package controller;

import java.util.function.BiConsumer;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import model.Supplier;
import model.SupplierModel;
import view.SuppliersView;

/**
 * Controller for the Suppliers directory CRUD workspace.
 */
public class SuppliersController {
    private final SupplierModel model;
    private final SuppliersView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    public SuppliersController(
            SupplierModel model,
            SuppliersView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.model = model;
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
        view.addButton.setOnAction(e -> guarded(this::addSupplier));
        view.updateButton.setOnAction(e -> guarded(this::updateSupplier));
        view.deleteButton.setOnAction(e -> guarded(this::deleteSupplier));
        view.clearButton.setOnAction(e -> view.clearForm());
        view.table.getSelectionModel().selectedItemProperty().addListener((obs, o, selected) -> {
            if (selected != null) {
                view.fillForm(selected);
            }
        });
    }

    public void reload() {
        String q = view.searchField.getText();
        var list = (q == null || q.isBlank()) ? model.getAll() : model.search(q);
        view.showSuppliers(list, model.getProductCountsBySupplier());
    }

    public void startNewSupplier() {
        view.clearForm();
        view.idField.requestFocus();
    }

    private void addSupplier() {
        var supplier = readForm();
        if (model.exists(supplier.id())) {
            throw new IllegalArgumentException("Supplier ID already exists: " + supplier.id());
        }
        model.save(supplier);
        view.clearForm();
        onDataChanged.run();
        statusCallback.accept("Added supplier " + supplier.id(), false);
    }

    private void updateSupplier() {
        var supplier = readForm();
        String original = view.getSelectedOriginalId() != null ? view.getSelectedOriginalId() : supplier.id();
        if (!original.equals(supplier.id())) {
            throw new IllegalArgumentException("Supplier ID cannot be changed during update");
        }
        if (!model.exists(supplier.id())) {
            throw new IllegalArgumentException("Supplier not found: " + supplier.id());
        }
        model.save(supplier);
        onDataChanged.run();
        statusCallback.accept("Updated supplier " + supplier.id(), false);
    }

    private void deleteSupplier() {
        String id = view.getSelectedOriginalId() != null
                ? view.getSelectedOriginalId()
                : view.idField.getText().trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Select a supplier first");
        }
        var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete supplier '" + id + "'? Products linked to this supplier will keep their SKU records.",
                ButtonType.YES, ButtonType.NO);
        if (view.getRoot().getScene() != null) {
            confirm.initOwner(view.getRoot().getScene().getWindow());
        }
        confirm.setHeaderText("Confirm supplier deletion");
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }
        if (model.remove(id)) {
            view.clearForm();
            onDataChanged.run();
            statusCallback.accept("Removed supplier " + id, false);
        } else {
            throw new IllegalArgumentException("Supplier not found: " + id);
        }
    }

    private Supplier readForm() {
        int leadDays = InventoryController.parseNonNegativeInt(view.leadTimeField.getText(), "Lead time days");
        return new Supplier(
                view.idField.getText(),
                view.nameField.getText(),
                view.contactField.getText(),
                view.emailField.getText(),
                view.phoneField.getText(),
                view.addressField.getText(),
                leadDays,
                view.notesField.getText()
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
