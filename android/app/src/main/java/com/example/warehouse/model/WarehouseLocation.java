package com.example.warehouse.model;

import java.util.Objects;

/**
 * Physical company warehouse or storage zone record.
 */
public record WarehouseLocation(
        String id,
        String name,
        String address,
        String managerName,
        int capacity,
        boolean active
) {
    public WarehouseLocation {
        id = Objects.requireNonNull(id, "Warehouse ID is required").trim();
        name = Objects.requireNonNull(name, "Warehouse name is required").trim();
        address = address == null ? "" : address.trim();
        managerName = managerName == null ? "" : managerName.trim();

        if (id.isEmpty() || id.length() > 50) {
            throw new IllegalArgumentException("Warehouse ID must be between 1 and 50 characters");
        }
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("Warehouse name must be between 1 and 100 characters");
        }
        if (capacity <= 0) {
            throw new IllegalArgumentException("Capacity must be greater than zero");
        }
    }

    @Override
    public String toString() {
        return id + " - " + name;
    }
}
