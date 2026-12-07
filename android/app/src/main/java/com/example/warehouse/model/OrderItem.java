package com.example.warehouse.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Line item belonging to a purchase or dispatch warehouse order.
 */
public record OrderItem(
        long id,
        String orderId,
        String productId,
        String productName,
        int quantity,
        BigDecimal unitPrice
) {
    public OrderItem(String productId, String productName, int quantity, BigDecimal unitPrice) {
        this(0L, "", productId, productName, quantity, unitPrice);
    }

    public OrderItem {
        orderId = orderId == null ? "" : orderId.trim();
        productId = Objects.requireNonNull(productId, "Product ID is required").trim();
        productName = productName == null ? "" : productName.trim();
        unitPrice = Objects.requireNonNull(unitPrice, "Unit price is required").setScale(2, RoundingMode.HALF_UP);

        if (productId.isEmpty()) {
            throw new IllegalArgumentException("Product ID is required on order item");
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("Order item quantity must be positive");
        }
        if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Order item unit price cannot be negative");
        }
    }

    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
    }
}
