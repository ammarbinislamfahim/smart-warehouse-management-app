package com.example.warehouse.model;

import java.time.LocalDateTime;

/**
 * Audit entry representing a single stock change chained with SHA-256 hashes.
 */
public record StockMovement(
        long id,
        String productId,
        String productName,
        String warehouseId,
        MovementType type,
        int quantityDelta,
        int quantityBefore,
        int quantityAfter,
        String referenceNo,
        String reason,
        String createdBy,
        LocalDateTime createdAt,
        String prevHash,
        String entryHash
) {
    public enum MovementType {
        RECEIPT("Receipt", true),
        DISPATCH("Dispatch", false),
        ADJUSTMENT("Adjustment", true),
        RETURN("Return", true),
        EXPIRED_WRITEOFF("Expired write-off", false),
        TRANSFER("Transfer", true);

        private final String label;
        private final boolean defaultInbound;

        MovementType(String label, boolean defaultInbound) {
            this.label = label;
            this.defaultInbound = defaultInbound;
        }

        public String label() {
            return label;
        }

        public boolean isDefaultInbound() {
            return defaultInbound;
        }

        public static MovementType fromString(String value) {
            for (var t : values()) {
                if (t.name().equalsIgnoreCase(value) || t.label.equalsIgnoreCase(value)) {
                    return t;
                }
            }
            throw new IllegalArgumentException("Unknown movement type: " + value);
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public String formattedDelta() {
        return (quantityDelta >= 0 ? "+" : "") + quantityDelta;
    }

    public String shortHash() {
        if (entryHash == null || entryHash.length() < 10) {
            return "-";
        }
        return entryHash.substring(0, 10);
    }
}
