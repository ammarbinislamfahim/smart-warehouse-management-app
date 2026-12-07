package model;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import model.Order.OrderStatus;
import model.Order.OrderType;
import model.StockMovement.MovementType;

/**
 * JDBC repository for inbound purchase orders and outbound dispatch orders.
 */
public class OrderModel {
    private final Database db;

    public OrderModel() {
        this(new Database());
    }

    public OrderModel(Database db) {
        this.db = db;
    }

    public List<Order> getAll() {
        return filter("", null, null);
    }

    public List<Order> filter(String query, OrderType typeFilter, OrderStatus statusFilter) {
        var like = Database.likeContains(query);
        var esc = db.likeEscape();
        var sql = new StringBuilder("""
                SELECT * FROM warehouse_orders
                WHERE (
                    LOWER(id) LIKE ? %s
                    OR LOWER(partner_name) LIKE ? %s
                    OR LOWER(notes) LIKE ? %s
                )
                """.formatted(esc, esc, esc));
        var params = new ArrayList<String>();
        params.add(like);
        params.add(like);
        params.add(like);

        if (typeFilter != null) {
            sql.append(" AND order_type = ?");
            params.add(typeFilter.name());
        }
        if (statusFilter != null) {
            sql.append(" AND status = ?");
            params.add(statusFilter.name());
        }
        sql.append(" ORDER BY order_date DESC, id DESC");

        var orders = new ArrayList<Order>();
        try (var c = db.connect(); var ps = c.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setString(i + 1, params.get(i));
            }
            var itemsByOrder = loadAllItems(c);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    orders.add(mapOrder(rs, itemsByOrder));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not load warehouse orders", e);
        }
        return orders;
    }

    public Optional<Order> find(String orderId) {
        try (var c = db.connect(); var ps = c.prepareStatement("SELECT * FROM warehouse_orders WHERE id = ?")) {
            ps.setString(1, orderId);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                var items = loadItemsForOrder(c, orderId);
                return Optional.of(new Order(
                        rs.getString("id"),
                        OrderType.fromString(rs.getString("order_type")),
                        rs.getString("partner_name"),
                        rs.getString("supplier_id"),
                        rs.getString("warehouse_id"),
                        OrderStatus.fromString(rs.getString("status")),
                        rs.getDate("order_date").toLocalDate(),
                        rs.getDate("expected_date").toLocalDate(),
                        rs.getString("notes"),
                        items
                ));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not find order", e);
        }
    }

    public boolean exists(String orderId) {
        return find(orderId).isPresent();
    }

    public void save(Order order) {
        if (order.items().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one product line item");
        }
        db.withTransaction("Could not save warehouse order", c -> {
            try (var check = c.prepareStatement("SELECT status FROM warehouse_orders WHERE id = ? FOR UPDATE")) {
                check.setString(1, order.id());
                try (var rs = check.executeQuery()) {
                    if (rs.next() && OrderStatus.fromString(rs.getString("status")) == OrderStatus.COMPLETED) {
                        throw new IllegalArgumentException("Completed orders cannot be modified");
                    }
                }
            }

            var upsertOrder = """
                    INSERT INTO warehouse_orders (
                      id, order_type, partner_name, supplier_id, warehouse_id, status, order_date, expected_date, notes
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    ON DUPLICATE KEY UPDATE
                      order_type = VALUES(order_type),
                      partner_name = VALUES(partner_name),
                      supplier_id = VALUES(supplier_id),
                      warehouse_id = VALUES(warehouse_id),
                      status = VALUES(status),
                      order_date = VALUES(order_date),
                      expected_date = VALUES(expected_date),
                      notes = VALUES(notes)
                    """;
            try (var ps = c.prepareStatement(upsertOrder)) {
                ps.setString(1, order.id());
                ps.setString(2, order.type().name());
                ps.setString(3, order.partnerName());
                if (order.supplierId() == null) {
                    ps.setNull(4, Types.VARCHAR);
                } else {
                    ps.setString(4, order.supplierId());
                }
                if (order.warehouseId() == null) {
                    ps.setNull(5, Types.VARCHAR);
                } else {
                    ps.setString(5, order.warehouseId());
                }
                ps.setString(6, order.status().name());
                ps.setDate(7, Date.valueOf(order.orderDate()));
                ps.setDate(8, Date.valueOf(order.expectedDate()));
                ps.setString(9, order.notes());
                ps.executeUpdate();
            }

            try (var del = c.prepareStatement("DELETE FROM warehouse_order_items WHERE order_id = ?")) {
                del.setString(1, order.id());
                del.executeUpdate();
            }

            var insertItem = """
                    INSERT INTO warehouse_order_items (order_id, product_id, quantity, unit_price)
                    VALUES (?, ?, ?, ?)
                    """;
            try (var ps = c.prepareStatement(insertItem)) {
                for (var item : order.items()) {
                    ps.setString(1, order.id());
                    ps.setString(2, item.productId());
                    ps.setInt(3, item.quantity());
                    ps.setBigDecimal(4, item.unitPrice());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }

    /**
     * Atomically fulfills a PENDING order: updates inventory quantities and records stock ledger entries.
     */
    public void fulfillOrder(String orderId, String operator) {
        db.withTransaction("Could not fulfill warehouse order", c -> {
            OrderType type;
            OrderStatus status;
            String partner;

            try (var ps = c.prepareStatement("SELECT order_type, status, partner_name FROM warehouse_orders WHERE id = ? FOR UPDATE")) {
                ps.setString(1, orderId);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Order not found: " + orderId);
                    }
                    type = OrderType.fromString(rs.getString("order_type"));
                    status = OrderStatus.fromString(rs.getString("status"));
                    partner = rs.getString("partner_name");
                }
            }

            if (status != OrderStatus.PENDING) {
                throw new IllegalArgumentException("Only pending orders can be fulfilled (current status: " + status.label() + ")");
            }

            var items = loadItemsForOrder(c, orderId);
            if (items.isEmpty()) {
                throw new IllegalArgumentException("Order has no line items to fulfill");
            }

            var movementType = (type == OrderType.PURCHASE) ? MovementType.RECEIPT : MovementType.DISPATCH;
            var reason = (type == OrderType.PURCHASE ? "Received from " : "Dispatched to ") + partner;

            for (var item : items) {
                int delta = (type == OrderType.PURCHASE) ? item.quantity() : -item.quantity();
                StockMovementModel.applyStockChange(
                        c, item.productId(), movementType, delta, orderId, reason, operator
                );
            }

            try (var update = c.prepareStatement("UPDATE warehouse_orders SET status = ? WHERE id = ?")) {
                update.setString(1, OrderStatus.COMPLETED.name());
                update.setString(2, orderId);
                update.executeUpdate();
            }
            return null;
        });
    }

    public void cancelOrder(String orderId) {
        db.withTransaction("Could not cancel order", c -> {
            try (var ps = c.prepareStatement("SELECT status FROM warehouse_orders WHERE id = ? FOR UPDATE")) {
                ps.setString(1, orderId);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new IllegalArgumentException("Order not found: " + orderId);
                    }
                    if (OrderStatus.fromString(rs.getString("status")) == OrderStatus.COMPLETED) {
                        throw new IllegalArgumentException("Completed orders cannot be cancelled");
                    }
                }
            }
            try (var update = c.prepareStatement("UPDATE warehouse_orders SET status = ? WHERE id = ?")) {
                update.setString(1, OrderStatus.CANCELLED.name());
                update.setString(2, orderId);
                update.executeUpdate();
            }
            return null;
        });
    }

    public boolean remove(String orderId) {
        try (var c = db.connect(); var ps = c.prepareStatement("DELETE FROM warehouse_orders WHERE id = ?")) {
            ps.setString(1, orderId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            throw new IllegalStateException("Could not delete order", e);
        }
    }

    private Order mapOrder(ResultSet rs, Map<String, List<OrderItem>> itemsByOrder) throws SQLException {
        String id = rs.getString("id");
        return new Order(
                id,
                OrderType.fromString(rs.getString("order_type")),
                rs.getString("partner_name"),
                rs.getString("supplier_id"),
                rs.getString("warehouse_id"),
                OrderStatus.fromString(rs.getString("status")),
                rs.getDate("order_date").toLocalDate(),
                rs.getDate("expected_date").toLocalDate(),
                rs.getString("notes"),
                itemsByOrder.getOrDefault(id, List.of())
        );
    }

    private Map<String, List<OrderItem>> loadAllItems(java.sql.Connection c) throws SQLException {
        var map = new LinkedHashMap<String, List<OrderItem>>();
        var sql = """
                SELECT i.*, COALESCE(p.name, '') AS product_name
                FROM warehouse_order_items i
                LEFT JOIN products p ON p.id = i.product_id
                ORDER BY i.id
                """;
        try (var ps = c.prepareStatement(sql); var rs = ps.executeQuery()) {
            while (rs.next()) {
                var item = new OrderItem(
                        rs.getLong("id"),
                        rs.getString("order_id"),
                        rs.getString("product_id"),
                        rs.getString("product_name"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price")
                );
                map.computeIfAbsent(item.orderId(), k -> new ArrayList<>()).add(item);
            }
        }
        return map;
    }

    private List<OrderItem> loadItemsForOrder(java.sql.Connection c, String orderId) throws SQLException {
        var list = new ArrayList<OrderItem>();
        var sql = """
                SELECT i.*, COALESCE(p.name, '') AS product_name
                FROM warehouse_order_items i
                LEFT JOIN products p ON p.id = i.product_id
                WHERE i.order_id = ?
                ORDER BY i.id
                """;
        try (var ps = c.prepareStatement(sql)) {
            ps.setString(1, orderId);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new OrderItem(
                            rs.getLong("id"),
                            rs.getString("order_id"),
                            rs.getString("product_id"),
                            rs.getString("product_name"),
                            rs.getInt("quantity"),
                            rs.getBigDecimal("unit_price")
                    ));
                }
            }
        }
        return list;
    }
}
