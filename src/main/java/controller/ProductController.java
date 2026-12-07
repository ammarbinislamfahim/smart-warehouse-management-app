package controller;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;

import model.Product;
import model.ProductModel;
import model.StockMovement.MovementType;
import model.StockMovementModel;
import view.ProductView;

/**
 * Console MVC controller for warehouse inventory and stock ledger operations.
 */
public class ProductController {
    private final ProductModel model;
    private final StockMovementModel movementModel;
    private final ProductView view;

    public ProductController(ProductModel model, ProductView view) {
        this(model, new StockMovementModel(), view);
    }

    public ProductController(ProductModel model, StockMovementModel movementModel, ProductView view) {
        this.model = model;
        this.movementModel = movementModel;
        this.view = view;
    }

    public void run() {
        while (true) {
            var choice = view.showMenuAndGetChoice().trim();
            try {
                switch (choice) {
                    case "1" -> addProduct();
                    case "2" -> removeProduct();
                    case "3" -> searchProduct();
                    case "4" -> editProduct();
                    case "5" -> showAllProducts();
                    case "6" -> recordMovement();
                    case "7" -> showRecentMovements();
                    case "0" -> {
                        view.showMessage("Goodbye.");
                        return;
                    }
                    default -> view.showMessage("Invalid choice.");
                }
            } catch (IllegalArgumentException e) {
                view.showMessage("Validation error: " + e.getMessage());
            } catch (IllegalStateException e) {
                var cause = e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : "";
                view.showMessage("Database error: " + e.getMessage() + cause);
            }
        }
    }

    private void addProduct() {
        var id = view.prompt("Enter Product ID (max 50 chars): ");
        if (id.isEmpty() || id.length() > 50) {
            view.showMessage("ID must be between 1 and 50 characters.");
            return;
        }
        if (model.exists(id)) {
            view.showMessage("Product ID already exists.");
            return;
        }

        var name = view.prompt("Enter Product Name (max 100 chars): ");
        if (name.isEmpty() || name.length() > 100) {
            view.showMessage("Name must be between 1 and 100 characters.");
            return;
        }

        var category = view.prompt("Enter Category (blank for General): ");
        var bin = view.prompt("Enter Bin Location (blank for A-01-01): ");
        var makingDate = view.readDate("Enter Making Date (YYYY-MM-DD): ");
        var expiryDate = view.readDate("Enter Expiry Date (YYYY-MM-DD): ");
        if (!expiryDate.isAfter(makingDate)) {
            view.showMessage("Expiry date must be after making date.");
            return;
        }

        var costPrice = view.readPrice("Enter Cost Price: ");
        var price = view.readPrice("Enter Unit Price: ");
        var quantity = view.readQuantity("Enter Quantity in Stock: ");
        var reorderLevel = view.readQuantity("Enter Reorder Level: ");
        var unit = view.prompt("Enter Unit (blank for pcs): ");

        model.save(new Product(
                id, name, category, null, null, bin,
                makingDate, expiryDate, costPrice, price, quantity, reorderLevel, unit
        ));
        view.showMessage("Product added.");
    }

    private void removeProduct() {
        var id = view.prompt("Enter Product ID to remove: ");
        if (id.isEmpty()) {
            view.showMessage("Product ID cannot be empty.");
            return;
        }
        view.showMessage(model.remove(id) ? "Product removed." : "Product not found.");
    }

    private void searchProduct() {
        var results = model.search(view.prompt("Enter product name, ID, category, or bin: "));
        if (results.isEmpty()) {
            view.showMessage("No matching products.");
        } else {
            view.showProducts(results);
        }
    }

    private void editProduct() {
        var id = view.prompt("Enter Product ID to edit: ");
        var found = model.find(id);
        if (found.isEmpty()) {
            view.showMessage("Product not found.");
            return;
        }

        var product = found.get();
        view.showMessage("Editing product: " + product);

        var name = product.name();
        var category = product.category();
        var bin = product.binLocation();
        var makingDate = product.makingDate();
        var expiryDate = product.expiryDate();
        var costPrice = product.costPrice();
        var price = product.price();
        var quantity = product.quantity();
        var reorderLevel = product.reorderLevel();
        var unit = product.unit();

        var newName = view.prompt("New Name (blank to keep): ");
        if (!newName.isEmpty()) {
            name = newName;
        }

        var newCategory = view.prompt("New Category (blank to keep): ");
        if (!newCategory.isEmpty()) {
            category = newCategory;
        }

        var newBin = view.prompt("New Bin Location (blank to keep): ");
        if (!newBin.isEmpty()) {
            bin = newBin;
        }

        // Parse both dates independently before checking their ordering so shifting ranges works in one pass.
        var candidateMaking = makingDate;
        var makingText = view.prompt("New Making Date (YYYY-MM-DD, blank to keep): ");
        if (!makingText.isEmpty()) {
            try {
                candidateMaking = LocalDate.parse(makingText);
            } catch (DateTimeParseException e) {
                view.showMessage("Invalid making date format; keeping existing date.");
            }
        }

        var candidateExpiry = expiryDate;
        var expiryText = view.prompt("New Expiry Date (YYYY-MM-DD, blank to keep): ");
        if (!expiryText.isEmpty()) {
            try {
                candidateExpiry = LocalDate.parse(expiryText);
            } catch (DateTimeParseException e) {
                view.showMessage("Invalid expiry date format; keeping existing date.");
            }
        }

        if (candidateExpiry.isAfter(candidateMaking)) {
            makingDate = candidateMaking;
            expiryDate = candidateExpiry;
        } else {
            view.showMessage("Expiry date must be after making date; keeping existing dates.");
        }

        var costText = view.prompt("New Cost Price (blank to keep): ");
        if (!costText.isEmpty()) {
            costPrice = parsePriceOrKeep(costText, costPrice);
        }

        var priceText = view.prompt("New Price (blank to keep): ");
        if (!priceText.isEmpty()) {
            price = parsePriceOrKeep(priceText, price);
        }

        var quantityText = view.prompt("New Quantity (blank to keep): ");
        if (!quantityText.isEmpty()) {
            quantity = parseNonNegativeIntOrKeep(quantityText, quantity, "quantity");
        }

        var reorderText = view.prompt("New Reorder Level (blank to keep): ");
        if (!reorderText.isEmpty()) {
            reorderLevel = parseNonNegativeIntOrKeep(reorderText, reorderLevel, "reorder level");
        }

        var newUnit = view.prompt("New Unit (blank to keep): ");
        if (!newUnit.isEmpty()) {
            unit = newUnit;
        }

        var updated = new Product(
                product.id(), name, category, product.supplierId(), product.warehouseId(), bin,
                makingDate, expiryDate, costPrice, price, quantity, reorderLevel, unit
        );
        model.save(updated);
        view.showMessage("Product updated: " + updated);
    }

    private BigDecimal parsePriceOrKeep(String text, BigDecimal fallback) {
        try {
            var parsed = new BigDecimal(text).setScale(2, RoundingMode.HALF_UP);
            if (parsed.compareTo(BigDecimal.ZERO) >= 0 && parsed.compareTo(Product.MAX_PRICE) <= 0) {
                return parsed;
            }
            view.showMessage("Price out of range; keeping existing value.");
        } catch (NumberFormatException e) {
            view.showMessage("Invalid price; keeping existing value.");
        }
        return fallback;
    }

    private int parseNonNegativeIntOrKeep(String text, int fallback, String label) {
        try {
            int parsed = Integer.parseInt(text);
            if (parsed >= 0) {
                return parsed;
            }
            view.showMessage("Cannot use negative " + label + "; keeping existing value.");
        } catch (NumberFormatException e) {
            view.showMessage("Invalid " + label + "; keeping existing value.");
        }
        return fallback;
    }

    private void showAllProducts() {
        if (model.isEmpty()) {
            view.showMessage("No products available.");
            return;
        }

        var products = model.getAll();
        view.showProducts(products);

        var expired = products.stream().filter(Product::isExpired).count();
        var expiring = products.stream().filter(Product::isExpiringSoon).count();
        var lowStock = products.stream().filter(Product::isLowStock).count();
        var value = products.stream().map(Product::stockValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        view.showMessage("%nTotal SKUs: %d | Expired: %d | Expiring soon: %d | Low stock: %d | Inventory value: Tk %,.2f"
                .formatted(products.size(), expired, expiring, lowStock, value));
    }

    private void recordMovement() {
        var productId = view.prompt("Enter Product ID: ");
        var typeText = view.prompt("Type (RECEIPT / DISPATCH / ADJUSTMENT / RETURN / EXPIRED_WRITEOFF): ");
        var type = MovementType.fromString(typeText);
        var amountText = view.prompt(type == MovementType.ADJUSTMENT ? "Signed delta (e.g. 10 or -5): " : "Quantity: ");
        int amount;
        try {
            amount = Integer.parseInt(amountText);
        } catch (NumberFormatException e) {
            view.showMessage("Invalid integer quantity.");
            return;
        }
        var ref = view.prompt("Reference number (e.g. PO-101): ");
        var reason = view.prompt("Reason: ");
        var saved = movementModel.recordMovement(productId, type, amount, ref, reason, "Console");
        view.showMessage("Recorded movement: " + saved.formattedDelta() + " (now " + saved.quantityAfter() + ")");
    }

    private void showRecentMovements() {
        var movements = movementModel.getRecent(15);
        if (movements.isEmpty()) {
            view.showMessage("No stock movements recorded yet.");
            return;
        }
        view.showMovements(movements);
    }
}
