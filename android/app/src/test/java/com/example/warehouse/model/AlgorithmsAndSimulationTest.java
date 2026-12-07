package com.example.warehouse.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.StockMovement.MovementType;

public class AlgorithmsAndSimulationTest {

    @Test
    public void movementTypeMatchesAllSixDesktopTypes() {
        assertEquals(6, MovementType.values().length);
        assertEquals(MovementType.RECEIPT, MovementType.fromString("RECEIPT"));
        assertEquals(MovementType.DISPATCH, MovementType.fromString("DISPATCH"));
        assertEquals(MovementType.ADJUSTMENT, MovementType.fromString("ADJUSTMENT"));
        assertEquals(MovementType.RETURN, MovementType.fromString("RETURN"));
        assertEquals(MovementType.EXPIRED_WRITEOFF, MovementType.fromString("EXPIRED_WRITEOFF"));
        assertEquals(MovementType.TRANSFER, MovementType.fromString("TRANSFER"));
    }

    @Test
    public void abcEoqKnapsackAndTwoOptProduceValidResults() {
        LocalDate today = LocalDate.now();
        List<Product> products = Arrays.asList(
                new Product("P001", "olive oil", "Oils", "SUP-02", "WH-DHAKA", "A-04-11",
                        today.minusDays(20), today.plusDays(300),
                        new BigDecimal("980.00"), new BigDecimal("1350.00"), 4, 12, "bottle"),
                new Product("P002", "basmati rice", "Dry", "SUP-04", "WH-DHAKA", "A-01-03",
                        today.minusDays(20), today.plusDays(300),
                        new BigDecimal("820.00"), new BigDecimal("1050.00"), 6, 15, "bag"),
                new Product("P003", "canned tomatoes", "Pantry", "SUP-02", "WH-GZP", "D-01-08",
                        today.minusDays(20), today.plusDays(300),
                        new BigDecimal("85.00"), new BigDecimal("130.00"), 240, 40, "tin")
        );

        var abc = WarehouseAlgorithms.analyzeAbcAndEoq(products, Collections.emptyList(), new BigDecimal("500"), 0.20);
        assertEquals(3, abc.size());
        assertEquals("A", abc.get(0).abcClass());
        assertTrue(abc.get(0).eoqUnits() > 0);

        BigDecimal budget = new BigDecimal("25000.00");
        var plan = WarehouseAlgorithms.optimizeRestock(products, budget);
        assertTrue(plan.totalCost().compareTo(budget) <= 0);
        assertFalse(plan.items().isEmpty());

        Map<String, Product> map = new HashMap<>();
        for (Product p : products) map.put(p.id(), p);
        List<OrderItem> items = Arrays.asList(
                new OrderItem("P003", "canned tomatoes", 5, new BigDecimal("130.00")),
                new OrderItem("P001", "olive oil", 2, new BigDecimal("1350.00")),
                new OrderItem("P002", "basmati rice", 3, new BigDecimal("1050.00"))
        );
        var route = WarehouseAlgorithms.optimizePickRoute(items, map);
        assertEquals(3, route.stops().size());
        assertTrue(route.optimizedMeters() <= route.naiveMeters() + 1e-6);
    }

    @Test
    public void monteCarloAndCopilotParserWorkOnJava17() {
        LocalDate today = LocalDate.now();
        Product p = new Product("P007", "olive oil 750ml", "Oils", "SUP-02", "WH-DHAKA", "A-04-11",
                today.minusDays(10), today.plusDays(300),
                new BigDecimal("980.00"), new BigDecimal("1350.00"), 12, 12, "bottle");
        List<StockMovement> moves = Arrays.asList(
                new StockMovement(1, "P007", "olive oil 750ml", "WH-DHAKA", MovementType.DISPATCH,
                        -8, 20, 12, "SO-1", "test", "Ops", LocalDateTime.now().minusDays(2), "0".repeat(64), "a".repeat(64))
        );

        var forecast = WarehouseSimulation.simulateForecast(p, moves, 7, 0.2, 2, 14, 300, 42L);
        assertEquals(15, forecast.bands().size());
        for (var b : forecast.bands()) {
            assertTrue(b.p10() <= b.p50());
            assertTrue(b.p50() <= b.p90());
        }

        var moveCmd = WarehouseSimulation.parseCopilotCommand(
                "restock 10 of P007",
                Collections.singletonList(p),
                Collections.emptyList(),
                Collections.emptyList());
        assertEquals(WarehouseSimulation.CopilotIntent.STOCK_MOVE, moveCmd.intent());
        assertEquals(MovementType.RECEIPT, moveCmd.movementType());
        assertEquals(Integer.valueOf(10), moveCmd.quantity());

        var verifyCmd = WarehouseSimulation.parseCopilotCommand(
                "verify ledger",
                Collections.singletonList(p),
                Collections.emptyList(),
                Collections.emptyList());
        assertEquals(WarehouseSimulation.CopilotIntent.VERIFY_INTEGRITY, verifyCmd.intent());
    }

    @Test
    public void autoPilotAvoidsDuplicateOrderIdsWhenOrderExists() {
        LocalDate today = LocalDate.now();
        Product low = new Product("P007", "olive oil", "Oils", "SUP-02", "WH-DHAKA", "A-04-11",
                today.minusDays(10), today.plusDays(300),
                new BigDecimal("980.00"), new BigDecimal("1350.00"), 4, 12, "bottle");
        Supplier sup = new Supplier("SUP-02", "Padma", "Elena", "", "", "", 7, "");
        java.util.Set<String> existingIds = new java.util.HashSet<>();
        java.util.List<Order> savedOrders = new java.util.ArrayList<>();

        AutoPilotEngine.WarehouseOps ops = new AutoPilotEngine.WarehouseOps() {
            @Override public List<Product> getAllProducts() { return Collections.singletonList(low); }
            @Override public List<Order> getAllOrders() { return savedOrders; }
            @Override public List<Supplier> getAllSuppliers() { return Collections.singletonList(sup); }
            @Override public List<StockMovement> getAllMovementsChronological() { return Collections.emptyList(); }
            @Override public StockMovement recordMovement(String pid, MovementType t, int a, String r, String reas, String op) { return null; }
            @Override public boolean orderExists(String orderId) {
                return existingIds.contains(orderId);
            }
            @Override public void saveOrder(Order order) {
                assertFalse("PO ID collision: " + order.id(), existingIds.contains(order.id()));
                existingIds.add(order.id());
                savedOrders.add(order);
            }
        };

        // Pre-populate the next 3 possible IDs to prove collision avoidance
        long base = System.currentTimeMillis() % 10000;
        for (int offset = 0; offset <= 3; offset++) {
            existingIds.add("PO-AUTO-" + (base + offset));
        }

        var report = AutoPilotEngine.run(true, false, ops);
        assertEquals(1, report.purchaseOrdersCreated());
        assertEquals(1, savedOrders.size());
    }
}
