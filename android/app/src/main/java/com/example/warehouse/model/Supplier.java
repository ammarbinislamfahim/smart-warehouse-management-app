package com.example.warehouse.model;

import java.util.Objects;

/**
 * Company vendor/supplier record.
 */
public record Supplier(
        String id,
        String name,
        String contactName,
        String email,
        String phone,
        String address,
        int leadTimeDays,
        String notes
) {
    public Supplier {
        id = Objects.requireNonNull(id, "Supplier ID is required").trim();
        name = Objects.requireNonNull(name, "Supplier name is required").trim();
        contactName = contactName == null ? "" : contactName.trim();
        email = email == null ? "" : email.trim();
        phone = phone == null ? "" : phone.trim();
        address = address == null ? "" : address.trim();
        notes = notes == null ? "" : notes.trim();

        if (id.isEmpty() || id.length() > 50) {
            throw new IllegalArgumentException("Supplier ID must be between 1 and 50 characters");
        }
        if (name.isEmpty() || name.length() > 100) {
            throw new IllegalArgumentException("Supplier name must be between 1 and 100 characters");
        }
        if (leadTimeDays < 0 || leadTimeDays > 365) {
            throw new IllegalArgumentException("Lead time days must be between 0 and 365");
        }
    }

    @Override
    public String toString() {
        return id + " - " + name;
    }
}
