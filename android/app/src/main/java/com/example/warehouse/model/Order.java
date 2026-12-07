package com.example.warehouse.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Inbound purchase order or outbound dispatch order.
 */
public record Order(
        String id,
        OrderType type,
        String partnerName,
        String supplierId,
        String warehouseId,
        OrderStatus status,
        LocalDate orderDate,
        LocalDate expectedDate,
        String notes,
        List<OrderItem> items
) {
    public enum OrderType {
        PURCHASE("Inbound PO"),
        DISPATCH("Outbound Dispatch");

        private final String label;

        OrderType(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static OrderType fromString(String value) {
            for (var t : values()) {
                if (t.name().equalsIgnoreCase(value) || t.label.equalsIgnoreCase(value)) {
                    return t;
                }
            }
            throw new IllegalArgumentException("Unknown order type: " + value);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public enum OrderStatus {
        PENDING("Pending"),
        COMPLETED("Completed"),
        CANCELLED("Cancelled");

        private final String label;

        OrderStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public static OrderStatus fromString(String value) {
            for (var s : values()) {
                if (s.name().equalsIgnoreCase(value) || s.label.equalsIgnoreCase(value)) {
                    return s;
                }
            }
            throw new IllegalArgumentException("Unknown order status: " + value);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public Order {
        id = Objects.requireNonNull(id, "Order ID is required").trim();
        type = Objects.requireNonNull(type, "Order type is required");
        partnerName = Objects.requireNonNull(partnerName, "Partner name is required").trim();
        supplierId = (supplierId == null || supplierId.trim().isEmpty()) ? null : supplierId.trim();
        warehouseId = (warehouseId == null || warehouseId.trim().isEmpty()) ? null : warehouseId.trim();
        status = status == null ? OrderStatus.PENDING : status;
        orderDate = Objects.requireNonNull(orderDate, "Order date is required");
        expectedDate = Objects.requireNonNull(expectedDate, "Expected date is required");
        notes = notes == null ? "" : notes.trim();
        items = items == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(items));

        if (id.isEmpty() || id.length() > 50) {
            throw new IllegalArgumentException("Order ID must be between 1 and 50 characters");
        }
        if (partnerName.isEmpty() || partnerName.length() > 120) {
            throw new IllegalArgumentException("Partner name must be between 1 and 120 characters");
        }
        if (expectedDate.isBefore(orderDate)) {
            throw new IllegalArgumentException("Expected date cannot be before order date");
        }
    }

    public int totalUnits() {
        int sum = 0;
        for (OrderItem item : items) {
            sum += item.quantity();
        }
        return sum;
    }

    public BigDecimal totalAmount() {
        BigDecimal total = BigDecimal.ZERO;
        for (OrderItem item : items) {
            total = total.add(item.lineTotal());
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }

    @Override
    public String toString() {
        return id + " · " + partnerName + " (" + status.label() + ")";
    }
}
