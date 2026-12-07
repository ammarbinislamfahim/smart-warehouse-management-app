package model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC repository for company warehouses and storage zones.
 */
public class WarehouseModel {
    private final Database db;

    public WarehouseModel() {
        this(new Database());
    }

    public WarehouseModel(Database db) {
        this.db = db;
    }

    private WarehouseLocation map(ResultSet rs) throws SQLException {
        return new WarehouseLocation(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("address"),
                rs.getString("manager_name"),
                rs.getInt("capacity"),
                rs.getBoolean("active")
        );
    }

    public boolean exists(String id) {
        return find(id).isPresent();
    }

    public Optional<WarehouseLocation> find(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("SELECT * FROM warehouses WHERE id = ?")) {
            ps.setString(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not find warehouse", e);
        }
    }

    public List<WarehouseLocation> getAll() {
        return query("SELECT * FROM warehouses ORDER BY id");
    }

    public List<WarehouseLocation> search(String text) {
        var like = Database.likeContains(text);
        var esc = db.likeEscape();
        var sql = """
                SELECT * FROM warehouses
                WHERE LOWER(id) LIKE ? %s
                   OR LOWER(name) LIKE ? %s
                   OR LOWER(manager_name) LIKE ? %s
                ORDER BY id
                """.formatted(esc, esc, esc);
        return query(sql, like, like, like);
    }

    public void save(WarehouseLocation w) {
        var sql = """
                INSERT INTO warehouses (id, name, address, manager_name, capacity, active)
                VALUES (?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  name = VALUES(name),
                  address = VALUES(address),
                  manager_name = VALUES(manager_name),
                  capacity = VALUES(capacity),
                  active = VALUES(active)
                """;
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            ps.setString(1, w.id());
            ps.setString(2, w.name());
            ps.setString(3, w.address());
            ps.setString(4, w.managerName());
            ps.setInt(5, w.capacity());
            ps.setBoolean(6, w.active());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save warehouse", e);
        }
    }

    public boolean remove(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("DELETE FROM warehouses WHERE id = ?")) {
            ps.setString(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not remove warehouse", e);
        }
    }

    public Map<String, Integer> getUnitsByWarehouse() {
        var units = new LinkedHashMap<String, Integer>();
        var sql = "SELECT warehouse_id, COALESCE(SUM(quantity), 0) FROM products WHERE warehouse_id IS NOT NULL GROUP BY warehouse_id";
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                units.put(rs.getString(1), rs.getInt(2));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not compute warehouse stock totals", e);
        }
        return units;
    }

    public Map<String, Integer> getSkuCountsByWarehouse() {
        var counts = new LinkedHashMap<String, Integer>();
        var sql = "SELECT warehouse_id, COUNT(*) FROM products WHERE warehouse_id IS NOT NULL GROUP BY warehouse_id";
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(rs.getString(1), rs.getInt(2));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not count warehouse SKUs", e);
        }
        return counts;
    }

    private List<WarehouseLocation> query(String sql, String... params) {
        var list = new ArrayList<WarehouseLocation>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setString(i + 1, params[i]);
            }
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(map(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read warehouses", e);
        }
        return list;
    }
}
