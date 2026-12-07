package com.example.warehouse.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.model.IntegrityReport;
import com.example.warehouse.model.StockMovement;
import com.example.warehouse.model.StockMovement.MovementType;

/**
 * Pure-Java SHA-256 hash chaining and signed-delta rules matching desktop StockMovementModel.
 */
public final class HashChain {
    public static final String GENESIS_HASH = String.join("", java.util.Collections.nCopies(64, "0"));

    private HashChain() {
    }

    public static String computeEntryHash(
            String prevHash,
            String productId,
            MovementType type,
            int delta,
            int before,
            int after,
            String referenceNo,
            String reason,
            String createdBy
    ) {
        String payload = String.join("|",
                prevHash == null ? "" : prevHash,
                productId == null ? "" : productId,
                type.name(),
                String.valueOf(delta),
                String.valueOf(before),
                String.valueOf(after),
                referenceNo == null ? "" : referenceNo,
                reason == null ? "" : reason,
                createdBy == null ? "" : createdBy
        );
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format(Locale.US, "%02x", b & 0xff));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public static IntegrityReport verifyChain(List<StockMovement> chronological) {
        if (chronological == null || chronological.isEmpty()) {
            return new IntegrityReport(true, 0, -1L, "Ledger is empty (0 entries)");
        }
        String expectedPrev = GENESIS_HASH;
        for (int i = 0; i < chronological.size(); i++) {
            var m = chronological.get(i);
            if (!expectedPrev.equals(m.prevHash())) {
                return new IntegrityReport(false, i + 1, m.id(),
                        "Chain break at entry #" + m.id() + ": prev_hash mismatch");
            }
            String recomputed = computeEntryHash(
                    expectedPrev,
                    m.productId(),
                    m.type(),
                    m.quantityDelta(),
                    m.quantityBefore(),
                    m.quantityAfter(),
                    m.referenceNo(),
                    m.reason(),
                    m.createdBy()
            );
            if (!recomputed.equals(m.entryHash())) {
                return new IntegrityReport(false, i + 1, m.id(),
                        "Tamper detected at entry #" + m.id() + " (" + m.productId() + "): audit signature mismatch");
            }
            expectedPrev = m.entryHash();
        }
        return new IntegrityReport(true, chronological.size(), -1L,
                "Audit chain verified: " + chronological.size() + " entries intact");
    }

    public static int computeSignedDelta(MovementType type, int amount) {
        if (type == null) {
            throw new IllegalArgumentException("Movement type is required");
        }
        return switch (type) {
            case RECEIPT, RETURN -> {
                if (amount <= 0) {
                    throw new IllegalArgumentException(type.label() + " quantity must be greater than zero");
                }
                yield amount;
            }
            case DISPATCH, EXPIRED_WRITEOFF -> {
                if (amount <= 0) {
                    throw new IllegalArgumentException(type.label() + " quantity must be greater than zero");
                }
                yield -amount;
            }
            case ADJUSTMENT -> {
                if (amount == 0) {
                    throw new IllegalArgumentException("Adjustment delta cannot be zero");
                }
                yield amount;
            }
            case TRANSFER -> 0;
        };
    }
}
