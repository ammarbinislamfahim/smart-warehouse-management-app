package com.example.warehouse.model;

/**
 * Result of walking the SHA-256 stock movement hash chain.
 */
public record IntegrityReport(boolean valid, int totalChecked, long brokenAtId, String detail) {
}
