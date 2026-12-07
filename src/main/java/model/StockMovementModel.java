package model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

import model.StockMovement.MovementType;

/**
 * Transactional stock ledger with SHA-256 hash chaining for tamper detection.
 */
public class StockMovementModel {
    public static final String GENESIS_HASH = "0".repeat(64);
    private final Database db;

    public record IntegrityReport(boolean valid, int totalChecked, long brokenAtId, String detail) {
    }

    public StockMovementModel() {
        this(new Database());
    }

    public StockMovementModel(Database db) {
        this.db = db;
    }

    private StockMovement map(ResultSet rs) throws SQLException {
        var ts = rs.getTimestamp("created_at");
        return new StockMovement(
                rs.getLong("id"),
                rs.getString("product_id"),
                rs.getString("product_name"),
                rs.getString("warehouse_id"),
                MovementType.fromString(rs.getString("movement_type")),
                rs.getInt("quantity_delta"),
                rs.getInt("quantity_before"),
                rs.getInt("quantity_after"),
                rs.getString("reference_no"),
                rs.getString("reason"),
                rs.getString("created_by"),
                ts == null ? null : ts.toLocalDateTime(),
                rs.getString("prev_hash"),
                rs.getString("entry_hash")
        );
    }

    public List<StockMovement> getRecent(int limit) {
        var sql = """
                SELECT m.*, COALESCE(p.name, '') AS product_name
                FROM stock_movements m
                LEFT JOIN products p ON p.id = m.product_id
                ORDER BY m.created_at DESC, m.id DESC
                LIMIT ?
                """;
        var result = new ArrayList<StockMovement>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            ps.setInt(1, Math.max(1, limit));
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load recent stock movements", e);
        }
        return result;
    }

    public List<StockMovement> getAllChronological() {
        var sql = """
                SELECT m.*, COALESCE(p.name, '') AS product_name
                FROM stock_movements m
                LEFT JOIN products p ON p.id = m.product_id
                ORDER BY m.id ASC
                """;
        var result = new ArrayList<StockMovement>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                result.add(map(rs));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read stock movement chain", e);
        }
        return result;
    }

    public List<StockMovement> search(String query, MovementType typeFilter) {
        var like = Database.likeContains(query);
        var esc = db.likeEscape();
        var sql = new StringBuilder("""
                SELECT m.*, COALESCE(p.name, '') AS product_name
                FROM stock_movements m
                LEFT JOIN products p ON p.id = m.product_id
                WHERE (
                    LOWER(m.product_id) LIKE ? %s
                    OR LOWER(COALESCE(p.name, '')) LIKE ? %s
                    OR LOWER(m.reference_no) LIKE ? %s
                    OR LOWER(m.reason) LIKE ? %s
                )
                """.formatted(esc, esc, esc, esc));
        if (typeFilter != null) {
            sql.append(" AND m.movement_type = ?");
        }
        sql.append(" ORDER BY m.created_at DESC, m.id DESC");

        var result = new ArrayList<StockMovement>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql.toString())) {
            ps.setString(1, like);
            ps.setString(2, like);
            ps.setString(3, like);
            ps.setString(4, like);
            if (typeFilter != null) {
                ps.setString(5, typeFilter.name());
            }
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not search stock movements", e);
        }
        return result;
    }

    public StockMovement recordMovement(
            String productId,
            MovementType type,
            int amount,
            String referenceNo,
            String reason,
            String createdBy
    ) {
        int delta = computeSignedDelta(type, amount);
        return db.withTransaction("Could not record stock movement", c ->
                applyStockChange(c, productId, type, delta, referenceNo, reason, createdBy));
    }

    /**
     * Verifies the SHA-256 hash chain across all persisted ledger entries.
     */
    public IntegrityReport verifyLedgerIntegrity() {
        return verifyChain(getAllChronological());
    }

    public static IntegrityReport verifyChain(List<StockMovement> chronological) {
        if (chronological.isEmpty()) {
            return new IntegrityReport(true, 0, -1, "Ledger is empty (0 entries)");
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
        return new IntegrityReport(true, chronological.size(), -1,
                "Audit chain verified: " + chronological.size() + " entries intact");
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
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    static int computeSignedDelta(MovementType type, int amount) {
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

    static StockMovement applyStockChange(
            Connection c,
            String productId,
            MovementType type,
            int delta,
            String referenceNo,
            String reason,
            String createdBy
    ) throws SQLException {
        int before;
        String warehouseId;
        String productName;

        try (var ps = c.prepareStatement("SELECT name, quantity, warehouse_id FROM products WHERE id = ? FOR UPDATE")) {
            ps.setString(1, productId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalArgumentException("Product not found: " + productId);
                }
                productName = rs.getString("name");
                before = rs.getInt("quantity");
                warehouseId = rs.getString("warehouse_id");
            }
        }

        int after = before + delta;
        if (after < 0) {
            throw new IllegalArgumentException(
                    "Insufficient stock for " + productId + ": available " + before + ", requested " + (-delta));
        }

        try (var update = c.prepareStatement("UPDATE products SET quantity = ? WHERE id = ?")) {
            update.setInt(1, after);
            update.setString(2, productId);
            update.executeUpdate();
        }

        String prevHash = GENESIS_HASH;
        try (var tail = c.prepareStatement("SELECT entry_hash FROM stock_movements ORDER BY id DESC LIMIT 1 FOR UPDATE");
             var rs = tail.executeQuery()) {
            if (rs.next()) {
                String found = rs.getString(1);
                if (found != null && !found.isBlank()) {
                    prevHash = found;
                }
            }
        }

        String ref = referenceNo == null ? "" : referenceNo.trim();
        String rsn = reason == null ? "" : reason.trim();
        String actor = (createdBy == null || createdBy.isBlank()) ? "Operations" : createdBy.trim();
        String entryHash = computeEntryHash(prevHash, productId, type, delta, before, after, ref, rsn, actor);

        long id = 0;
        var insertSql = """
                INSERT INTO stock_movements (
                  product_id, warehouse_id, movement_type, quantity_delta,
                  quantity_before, quantity_after, reference_no, reason, created_by,
                  prev_hash, entry_hash
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (var insert = c.prepareStatement(insertSql, PreparedStatement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, productId);
            if (warehouseId == null) {
                insert.setNull(2, Types.VARCHAR);
            } else {
                insert.setString(2, warehouseId);
            }
            insert.setString(3, type.name());
            insert.setInt(4, delta);
            insert.setInt(5, before);
            insert.setInt(6, after);
            insert.setString(7, ref);
            insert.setString(8, rsn);
            insert.setString(9, actor);
            insert.setString(10, prevHash);
            insert.setString(11, entryHash);
            insert.executeUpdate();

            try (var keys = insert.getGeneratedKeys()) {
                if (keys.next()) {
                    id = keys.getLong(1);
                }
            }
        }

        return new StockMovement(
                id, productId, productName, warehouseId, type, delta, before, after,
                ref, rsn, actor, null, prevHash, entryHash
        );
    }
}
