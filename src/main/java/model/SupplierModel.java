package model;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC repository for company suppliers.
 */
public class SupplierModel {
    private final Database db;

    public SupplierModel() {
        this(new Database());
    }

    public SupplierModel(Database db) {
        this.db = db;
    }

    private Supplier map(ResultSet rs) throws SQLException {
        return new Supplier(
                rs.getString("id"),
                rs.getString("name"),
                rs.getString("contact_name"),
                rs.getString("email"),
                rs.getString("phone"),
                rs.getString("address"),
                rs.getInt("lead_time_days"),
                rs.getString("notes")
        );
    }

    public boolean exists(String id) {
        return find(id).isPresent();
    }

    public Optional<Supplier> find(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("SELECT * FROM suppliers WHERE id = ?")) {
            ps.setString(1, id);
            try (var rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(map(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not find supplier", e);
        }
    }

    public List<Supplier> getAll() {
        return query("SELECT * FROM suppliers ORDER BY id");
    }

    public List<Supplier> search(String text) {
        var like = Database.likeContains(text);
        var esc = db.likeEscape();
        var sql = """
                SELECT * FROM suppliers
                WHERE LOWER(id) LIKE ? %s
                   OR LOWER(name) LIKE ? %s
                   OR LOWER(contact_name) LIKE ? %s
                   OR LOWER(email) LIKE ? %s
                ORDER BY id
                """.formatted(esc, esc, esc, esc);
        return query(sql, like, like, like, like);
    }

    public void save(Supplier s) {
        var sql = """
                INSERT INTO suppliers (id, name, contact_name, email, phone, address, lead_time_days, notes)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON DUPLICATE KEY UPDATE
                  name = VALUES(name),
                  contact_name = VALUES(contact_name),
                  email = VALUES(email),
                  phone = VALUES(phone),
                  address = VALUES(address),
                  lead_time_days = VALUES(lead_time_days),
                  notes = VALUES(notes)
                """;
        try (var c = db.connect(); var ps = c.prepareStatement(sql)) {
            ps.setString(1, s.id());
            ps.setString(2, s.name());
            ps.setString(3, s.contactName());
            ps.setString(4, s.email());
            ps.setString(5, s.phone());
            ps.setString(6, s.address());
            ps.setInt(7, s.leadTimeDays());
            ps.setString(8, s.notes());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save supplier", e);
        }
    }

    public boolean remove(String id) {
        try (var c = db.connect(); var ps = c.prepareStatement("DELETE FROM suppliers WHERE id = ?")) {
            ps.setString(1, id);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not remove supplier", e);
        }
    }

    public Map<String, Integer> getProductCountsBySupplier() {
        var counts = new LinkedHashMap<String, Integer>();
        var sql = "SELECT supplier_id, COUNT(*) FROM products WHERE supplier_id IS NOT NULL GROUP BY supplier_id";
        try (var c = db.connect(); var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(rs.getString(1), rs.getInt(2));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not count supplier products", e);
        }
        return counts;
    }

    private List<Supplier> query(String sql, String... params) {
        var list = new ArrayList<Supplier>();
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
            throw new IllegalStateException("Could not read suppliers", e);
        }
        return list;
    }
}
