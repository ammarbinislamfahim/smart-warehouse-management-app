package com.example.warehouse.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Objects;

/**
 * Immutable warehouse inventory SKU record with exact monetary math and stock/expiry rules.
 */
public record Product(
        String id,
        String name,
        String category,
        String supplierId,
        String warehouseId,
        String binLocation,
        LocalDate makingDate,
        LocalDate expiryDate,
        BigDecimal costPrice,
        BigDecimal price,
        int quantity,
        int reorderLevel,
        String unit
) {
    public static final int LOW_STOCK_LEVEL = 10;
    public static final int EXPIRY_WARNING_DAYS = 30;
    public static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    public Product {
        id = Objects.requireNonNull(id, "Product ID is required").trim();
        name = Objects.requireNonNull(name, "Product name is required").trim().toLowerCase(Locale.US);
        category = (category == null || category.trim().isEmpty()) ? "General" : category.trim();
        supplierId = (supplierId == null || supplierId.trim().isEmpty()) ? null : supplierId.trim();
        warehouseId = (warehouseId == null || warehouseId.trim().isEmpty()) ? null : warehouseId.trim();
        binLocation = (binLocation == null || binLocation.trim().isEmpty()) ? "A-01-01" : binLocation.trim().toUpperCase(Locale.US);
        makingDate = Objects.requireNonNull(makingDate, "Making date is required");
        expiryDate = Objects.requireNonNull(expiryDate, "Expiry date is required");
        costPrice = (costPrice == null ? BigDecimal.ZERO : costPrice).setScale(2, RoundingMode.HALF_UP);
        price = Objects.requireNonNull(price, "Unit price is required").setScale(2, RoundingMode.HALF_UP);
        unit = (unit == null || unit.trim().isEmpty()) ? "pcs" : unit.trim().toLowerCase(Locale.US);

        if (id.isEmpty() || id.length() > 50) {
            throw new IllegalArgumentException("Product ID must be between 1 and 50 characters");
        }
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("Product name must be between 1 and 100 characters");
        }
        if (!expiryDate.isAfter(makingDate)) {
            throw new IllegalArgumentException("Expiry date must be after making date");
        }
        if (costPrice.compareTo(BigDecimal.ZERO) < 0 || costPrice.compareTo(MAX_PRICE) > 0) {
            throw new IllegalArgumentException("Cost price must be between 0.00 and 99,999,999.99");
        }
        if (price.compareTo(BigDecimal.ZERO) < 0 || price.compareTo(MAX_PRICE) > 0) {
            throw new IllegalArgumentException("Unit price must be between 0.00 and 99,999,999.99");
        }
        if (quantity < 0) {
            throw new IllegalArgumentException("Quantity cannot be negative");
        }
        if (reorderLevel < 0) {
            throw new IllegalArgumentException("Reorder level cannot be negative");
        }
    }

    public long daysUntilExpiry() {
        return ChronoUnit.DAYS.between(LocalDate.now(), expiryDate);
    }

    public boolean isExpired() {
        return daysUntilExpiry() < 0;
    }

    public boolean isExpiringSoon() {
        return !isExpired() && daysUntilExpiry() <= EXPIRY_WARNING_DAYS;
    }

    public boolean isOutOfStock() {
        return quantity == 0;
    }

    public boolean isLowStock() {
        return quantity <= reorderLevel;
    }

    public BigDecimal stockValue() {
        return price.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    public BigDecimal costValue() {
        return costPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }

    public String status() {
        long days = daysUntilExpiry();
        if (days < 0) {
            return "Expired " + (-days) + "d ago";
        }
        if (days == 0) {
            return "Expires today";
        }
        if (days <= EXPIRY_WARNING_DAYS) {
            return days + "d left";
        }
        return "In date";
    }

    public String stockHealth() {
        if (quantity == 0) {
            return "Out of stock";
        }
        if (quantity <= reorderLevel) {
            return "Low stock";
        }
        return "In stock";
    }
}
