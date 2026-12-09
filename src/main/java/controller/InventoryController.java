package controller;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.BiConsumer;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import model.CsvExporter;
import model.Product;
import model.DesktopSession;
import model.ProductModel;
import model.StockMovementModel;
import model.Supplier;
import model.SupplierModel;
import model.WarehouseAlgorithms;
import model.WarehouseLocation;
import model.WarehouseModel;
import view.InventoryView;
import view.UiFormat;

/**
 * Controller for the Inventory workspace (CRUD, multi-filtering, stock adjustments, CSV export).
 */
public class InventoryController {
    private final ProductModel productModel;
    private final SupplierModel supplierModel;
    private final WarehouseModel warehouseModel;
    private final StockMovementModel movementModel;
    private final InventoryView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    private List<Product> allProducts = List.of();

    public InventoryController(
            ProductModel productModel,
            SupplierModel supplierModel,
            WarehouseModel warehouseModel,
            StockMovementModel movementModel,
            InventoryView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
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
        view.searchField.textProperty().addListener((obs, o, n) -> applyFilters());
        view.categoryFilter.setOnAction(e -> applyFilters());
        view.warehouseFilter.setOnAction(e -> applyFilters());
        view.healthFilter.setOnAction(e -> applyFilters());
        view.resetFilterButton.setOnAction(e -> resetFilters());
        view.exportButton.setOnAction(e -> guarded(this::exportCsv));

        view.addButton.setOnAction(e -> guarded(this::addProduct));
        view.updateButton.setOnAction(e -> guarded(this::updateProduct));
        view.deleteButton.setOnAction(e -> guarded(this::deleteProduct));
        view.clearButton.setOnAction(e -> view.clearForm());
        view.labelButton.setOnAction(e -> guarded(this::previewSelectedLabel));
        view.applyAdjustButton.setOnAction(e -> guarded(this::applyQuickStockMove));
        view.fuzzySuggestionButton.setOnAction(e -> {
            if (view.fuzzySuggestionButton.getUserData() instanceof Product p) {
                view.searchField.setText(p.id());
                focusProduct(p.id());
            }
        });

        view.table.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> {
            if (selected != null) {
                view.fillForm(selected);
            }
        });
    }

    public void reload() {
        allProducts = productModel.getAll();
        var categories = productModel.getCategories();
        var suppliers = supplierModel.getAll();
        var warehouses = warehouseModel.getAll();
        view.setReferenceOptions(categories, suppliers, warehouses);
        applyFilters();
    }

    public void focusProduct(String productId) {
        resetFilters();
        allProducts.stream()
                .filter(p -> p.id().equals(productId))
                .findFirst()
                .ifPresent(p -> {
                    view.table.getSelectionModel().select(p);
                    view.table.scrollTo(p);
                    view.fillForm(p);
                });
    }

    public void startNewProduct() {
        view.clearForm();
        view.idField.requestFocus();
    }

    private void resetFilters() {
        view.searchField.clear();
        view.categoryFilter.setValue("All categories");
        view.warehouseFilter.setValue("All warehouses");
        view.healthFilter.setValue("All status");
        applyFilters();
    }

    private void applyFilters() {
        String query = view.searchField.getText() == null ? "" : view.searchField.getText().trim().toLowerCase();
        String category = view.categoryFilter.getValue();
        String warehouse = view.warehouseFilter.getValue();
        String health = view.healthFilter.getValue();

        var filtered = allProducts.stream().filter(p -> {
            if (!query.isEmpty()) {
                boolean matches = p.id().toLowerCase().contains(query)
                        || p.name().toLowerCase().contains(query)
                        || p.category().toLowerCase().contains(query)
                        || p.binLocation().toLowerCase().contains(query);
                if (!matches) {
                    return false;
                }
            }
            if (category != null && !"All categories".equals(category) && !p.category().equalsIgnoreCase(category)) {
                return false;
            }
            if (warehouse != null && !"All warehouses".equals(warehouse)) {
                if (p.warehouseId() == null || !p.warehouseId().equals(warehouse)) {
                    return false;
                }
            }
            if (health != null && !"All status".equals(health)) {
                return switch (health) {
                    case "In stock" -> !p.isLowStock() && !p.isExpired();
                    case "Low stock" -> p.isLowStock() && !p.isOutOfStock();
                    case "Out of stock" -> p.isOutOfStock();
                    case "Expiring soon" -> p.isExpiringSoon();
                    case "Expired" -> p.isExpired();
                    default -> true;
                };
            }
            return true;
        }).toList();

        view.showProducts(filtered);
        if (filtered.isEmpty() && query.length() >= 2) {
            var suggestions = WarehouseAlgorithms.fuzzySuggest(query, allProducts, 1);
            if (!suggestions.isEmpty()) {
                view.showFuzzySuggestion(suggestions.getFirst());
            } else {
                view.hideFuzzySuggestion();
            }
        } else {
            view.hideFuzzySuggestion();
        }
        statusCallback.accept("Showing " + filtered.size() + " of " + allProducts.size() + " SKUs", false);
    }

    private void addProduct() {
        var product = readForm();
        if (productModel.exists(product.id())) {
            throw new IllegalArgumentException("Product ID already exists. Select it to update instead");
        }
        productModel.save(product);
        view.clearForm();
        onDataChanged.run();
        statusCallback.accept("Added SKU " + product.id(), false);
    }

    private void updateProduct() {
        var product = readForm();
        String targetId = view.getSelectedOriginalId() != null ? view.getSelectedOriginalId() : product.id();
        if (!targetId.equals(product.id())) {
            throw new IllegalArgumentException("SKU ID cannot be changed during update. Use New / Clear to create a new SKU");
        }
        if (!productModel.exists(product.id())) {
            throw new IllegalArgumentException("Product not found. Use Add SKU to create it");
        }
        productModel.save(product);
        onDataChanged.run();
        focusProduct(product.id());
        statusCallback.accept("Saved changes to SKU " + product.id(), false);
    }

    private void deleteProduct() {
        String id = view.getSelectedOriginalId() != null
                ? view.getSelectedOriginalId()
                : view.idField.getText().trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Select a SKU or enter its ID first");
        }
        var confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Delete SKU '" + id + "' and its stock movement history?",
                ButtonType.YES, ButtonType.NO);
        if (view.getRoot().getScene() != null) {
            confirm.initOwner(view.getRoot().getScene().getWindow());
        }
        confirm.setHeaderText("Confirm SKU deletion");
        if (confirm.showAndWait().orElse(ButtonType.NO) != ButtonType.YES) {
            return;
        }
        if (productModel.remove(id)) {
            view.clearForm();
            onDataChanged.run();
            statusCallback.accept("Removed SKU " + id, false);
        } else {
            throw new IllegalArgumentException("SKU not found: " + id);
        }
    }

    private void previewSelectedLabel() {
        var selected = view.table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            String id = view.getSelectedOriginalId() != null ? view.getSelectedOriginalId() : view.idField.getText().trim();
            selected = allProducts.stream().filter(p -> p.id().equals(id)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Select a product SKU to preview its warehouse label"));
        }
        view.showBarcodeLabelModal(selected);
    }

    private void applyQuickStockMove() {
        String id = view.getSelectedOriginalId() != null
                ? view.getSelectedOriginalId()
                : view.idField.getText().trim();
        if (id.isEmpty()) {
            throw new IllegalArgumentException("Select a SKU before recording a stock move");
        }
        var type = view.adjustTypeBox.getValue();
        int amount;
        try {
            amount = Integer.parseInt(view.adjustQtyField.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Enter a whole number quantity for the stock move");
        }
        String ref = view.adjustRefField.getText().trim();
        var saved = movementModel.recordMovement(id, type, amount, ref, "Inspector quick stock move",
                DesktopSession.operatorName());
        view.adjustQtyField.clear();
        view.adjustRefField.clear();
        onDataChanged.run();
        focusProduct(id);
        statusCallback.accept("Applied " + saved.formattedDelta() + " units to " + id + " (now " + saved.quantityAfter() + ")", false);
    }

    private void exportCsv() {
        var csv = CsvExporter.exportProducts(view.table.getItems());
        var file = Path.of("reports", "inventory-report-" + LocalDate.now() + ".csv");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, csv);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write CSV report", e);
        }
        statusCallback.accept("Exported inventory CSV to " + file.toAbsolutePath(), false);
    }

    private Product readForm() {
        String id = view.idField.getText().trim();
        String name = view.nameField.getText().trim();
        String category = view.categoryField.getEditor().getText().trim();
        if (category.isEmpty() && view.categoryField.getValue() != null) {
            category = view.categoryField.getValue();
        }
        Supplier sup = view.supplierField.getValue();
        WarehouseLocation wh = view.warehouseField.getValue();
        String bin = view.binField.getText().trim();
        LocalDate making = UiFormat.commitAndGetDate(view.makingPicker, "Making date");
        LocalDate expiry = UiFormat.commitAndGetDate(view.expiryPicker, "Expiry date");
        BigDecimal cost = parseMoney(view.costPriceField.getText(), "Cost price", true);
        BigDecimal price = parseMoney(view.priceField.getText(), "Unit price", false);
        int quantity = parseNonNegativeInt(view.quantityField.getText(), "Quantity");
        int reorder = parseNonNegativeInt(view.reorderField.getText(), "Reorder level");
        String unit = view.unitField.getText().trim();

        return new Product(
                id,
                name,
                category,
                sup == null ? null : sup.id(),
                wh == null ? null : wh.id(),
                bin,
                making,
                expiry,
                cost,
                price,
                quantity,
                reorder,
                unit
        );
    }

    static BigDecimal parseMoney(String raw, String label, boolean allowBlankZero) {
        String text = raw == null ? "" : raw.trim().replace(",", ".");
        if (text.isEmpty() && allowBlankZero) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(text).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a valid decimal number like 12.50");
        }
    }

    static int parseNonNegativeInt(String raw, String label) {
        String text = raw == null ? "" : raw.trim();
        try {
            int value = Integer.parseInt(text);
            if (value < 0) {
                throw new IllegalArgumentException(label + " cannot be negative");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + " must be a whole number");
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
