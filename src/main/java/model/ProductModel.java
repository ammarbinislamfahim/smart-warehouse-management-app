package model;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC repository for warehouse products (CRUD, search, filtering, valuation).
 */
public class ProductModel {
    private final Database db;

    public ProductModel() {
        this(new Database());
    }

    public ProductModel(Database db) {
        this.db = db;
    }

    private Product map(ResultSet rs) throws SQLException {
        return new Product(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("category"),
                rs.getString("supplier_id"),
                rs.getString("warehouse_id"),
                rs.getString("bin_location"),
                rs.getDate("making_date").toLocalDate(),
                rs.getDate("expiry_date").toLocalDate(),
                rs.getBigDecimal("cost_price"),
                rs.getBigDecimal("price"),
                rs.getInt("quantity"),
                rs.getInt("reorder_level"),
                rs.getString("unit")
        );
    }

    public boolean exists(String id) {
        return find(id).isPresent();
    }

    public void save(Product p) {
        var sql = """
                INSERT INTO products (
                  id, name, category, supplier_id, warehouse_id, bin_location,
                  making_date, expiry_date, cost_price, price, quantity, reorder_level, unit
                )
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  name = VALUES(name),
                  category = VALUES(category),
                  supplier_id = VALUES(supplier_id),
                  warehouse_id = VALUES(warehouse_id),
                  bin_location = VALUES(bin_location),
                  making_date = VALUES(making_date),
                  expiry_date = VALUES(expiry_date),
                  cost_price = VALUES(cost_price),
                  price = VALUES(price),
                  quantity = VALUES(quantity),
                  reorder_level = VALUES(reorder_level),
                  unit = VALUES(unit)
                """;
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            ps.setString(1, p.id());
            ps.setString(2, p.name());
            ps.setString(3, p.category());
            setNullableString(ps, 4, p.supplierId());
            setNullableString(ps, 5, p.warehouseId());
            ps.setString(6, p.binLocation());
            ps.setDate(7, Date.valueOf(p.makingDate()));
            ps.setDate(8, Date.valueOf(p.expiryDate()));
            ps.setBigDecimal(9, p.costPrice());
            ps.setBigDecimal(10, p.price());
            ps.setInt(11, p.quantity());
            ps.setInt(12, p.reorderLevel());
            ps.setString(13, p.unit());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save product", e);
        }
    }

    public void transferWarehouse(String productId, String targetWarehouseId, String reason, String operator) {
        if (targetWarehouseId == null || targetWarehouseId.isBlank()) {
            throw new IllegalArgumentException("Select a destination warehouse");
        }
        db.withTransaction("Could not transfer product between warehouses", c -> {
            String currentWh;
            try (var ps = c.prepareStatement("SELECT warehouse_id FROM products WHERE id = ? FOR UPDATE")) {
                ps.setString(1, productId);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Product not found: " + productId);
                    }
                    currentWh = rs.getString("warehouse_id");
                }
            }
            if (targetWarehouseId.equals(currentWh)) {
                throw new IllegalArgumentException(productId + " is already stored in " + targetWarehouseId);
            }
            try (var upd = c.prepareStatement("UPDATE products SET warehouse_id = ? WHERE id = ?")) {
                upd.setString(1, targetWarehouseId);
                upd.setString(2, productId);
                upd.executeUpdate();
            }
            String note = (currentWh == null ? "Unassigned" : currentWh) + " -> " + targetWarehouseId
                    + (reason == null || reason.isBlank() ? "" : " (" + reason.trim() + ")");
            StockMovementModel.applyStockChange(
                    c, productId, StockMovement.MovementType.TRANSFER, 0,
                    "TRF-" + targetWarehouseId, note, operator);
            return null;
        });
    }

    public boolean remove(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("DELETE FROM products WHERE id = ?")) {
            ps.setString(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLIntegrityConstraintViolationException e) {
            throw new IllegalArgumentException("Cannot delete product referenced by an existing order");
        } catch (SQLException e) {
            throw new IllegalStateException("Could not remove product", e);
        }
    }

    public Optional<Product> find(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("SELECT * FROM products WHERE id = ?")) {
            ps.setString(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not find product", e);
        }
    }

    public List<Product> search(String query) {
        var like = Database.likeContains(query);
        var esc = db.likeEscape();
        var sql = """
                SELECT * FROM products
                WHERE LOWER(id) LIKE ? %s
                   OR LOWER(name) LIKE ? %s
                   OR LOWER(category) LIKE ? %s
                   OR LOWER(bin_location) LIKE ? %s
                ORDER BY expiry_date, id
                """.formatted(esc, esc, esc, esc);
        return list(sql, like, like, like, like);
    }

    public List<Product> getAll() {
        return list("SELECT * FROM products ORDER BY expiry_date, id");
    }

    public boolean isEmpty() {
        try (var c = db.connect();
             var ps = c.prepareStatement("SELECT 1 FROM products LIMIT 1");
             var rs = ps.executeQuery()) {
            return !rs.next();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not check product inventory", e);
        }
    }

    public List<String> getCategories() {
        var categories = new ArrayList<String>();
        var sql = "SELECT DISTINCT category FROM products ORDER BY category";
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                categories.add(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read product categories", e);
        }
        return categories;
    }

    public Map<String, BigDecimal> getCategoryValuations() {
        var totals = new LinkedHashMap<String, BigDecimal>();
        var sql = """
                SELECT category, COALESCE(SUM(price * quantity), 0) AS total_value
                FROM products
                GROUP BY category
                ORDER BY total_value DESC
                """;
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                totals.put(rs.getString("category"), rs.getBigDecimal("total_value"));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not compute category valuations", e);
        }
        return totals;
    }

    private List<Product> list(String sql, String... params) {
        var result = new ArrayList<Product>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setString(i + 1, params[i]);
            }
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read products", e);
        }
        return result;
    }

    private static void setNullableString(java.sql.PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null || value.isBlank()) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }
}
