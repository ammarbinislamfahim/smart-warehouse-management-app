package com.example.warehouse.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.StockMovement.MovementType;

/**
 * Rule-based autonomous warehouse Auto-Pilot engine:
 * - Audits expired batches for FEFO quarantine write-off
 * - Detects uncovered low-stock SKUs and generates EOQ-aligned Purchase Orders
 */
public final class AutoPilotEngine {

    public interface WarehouseOps {
        List<Product> getAllProducts();
        List<Order> getAllOrders();
        List<Supplier> getAllSuppliers();
        List<StockMovement> getAllMovementsChronological();
        StockMovement recordMovement(String productId, MovementType type, int amount, String ref, String reason, String operator);
        boolean orderExists(String orderId);
        void saveOrder(Order order);
    }

    public record AutoPilotReport(
            int expiredQuarantined,
            int expiredUnitsRemoved,
            int purchaseOrdersCreated,
            int skusRestocked,
            BigDecimal totalPoSpendTk,
            List<String> decisionLog
    ) {
    }

    private AutoPilotEngine() {
    }

    public static AutoPilotReport run(boolean executeAutoPo, boolean quarantineExpired, WarehouseOps ops) {
        var products = ops.getAllProducts();
        var orders = ops.getAllOrders();
        var suppliers = new HashMap<String, Supplier>();
        for (var s : ops.getAllSuppliers()) {
            suppliers.put(s.id(), s);
        }

        Set<String> coveredSkus = new HashSet<>();
        for (var o : orders) {
            if (o.type() == OrderType.PURCHASE && o.status() == OrderStatus.PENDING) {
                for (var item : o.items()) {
                    coveredSkus.add(item.productId());
                }
            }
        }

        var log = new ArrayList<String>();
        int expiredCount = 0;
        int expiredUnits = 0;

        for (var p : products) {
            if (p.isExpired() && p.quantity() > 0) {
                if (quarantineExpired) {
                    var saved = ops.recordMovement(
                            p.id(),
                            MovementType.EXPIRED_WRITEOFF,
                            p.quantity(),
                            "AUTO-FEFO",
                            "Auto-Pilot FEFO expired batch quarantine",
                            "Auto-Pilot"
                    );
                    expiredCount++;
                    expiredUnits += Math.abs(saved.quantityDelta());
                    log.add("[QUARANTINED] " + p.id() + " (" + p.name() + "): wrote off "
                            + Math.abs(saved.quantityDelta()) + " expired " + p.unit()
                            + " · SHA-256 " + saved.shortHash());
                } else {
                    log.add("[EXPIRY ALERT] " + p.id() + " (" + p.name() + "): "
                            + p.quantity() + " " + p.unit() + " expired (" + p.status() + ")");
                }
            }
        }

        record DraftLine(Product product, int qty, BigDecimal unitCost) {
        }
        Map<String, List<DraftLine>> bySupplier = new LinkedHashMap<>();

        for (var p : products) {
            if (p.isExpired()) {
                continue;
            }
            if (p.isLowStock()) {
                if (coveredSkus.contains(p.id())) {
                    log.add("[SKIPPED] " + p.id() + " (" + p.name() + "): low stock (" + p.quantity()
                            + " <= " + p.reorderLevel() + "), already covered by pending PO");
                    continue;
                }
                int targetQty = Math.max(p.reorderLevel() * 2, 20) - p.quantity();
                targetQty = Math.max(10, targetQty);
                BigDecimal unitCost = p.costPrice().compareTo(BigDecimal.ZERO) > 0
                        ? p.costPrice()
                        : p.price().multiply(new BigDecimal("0.70")).setScale(2, RoundingMode.HALF_UP);
                String supKey = p.supplierId() == null ? "UNASSIGNED" : p.supplierId();
                bySupplier.computeIfAbsent(supKey, k -> new ArrayList<>())
                        .add(new DraftLine(p, targetQty, unitCost));
            }
        }

        int posCreated = 0;
        int skusRestocked = 0;
        BigDecimal totalSpend = BigDecimal.ZERO;
        long seedSeq = System.currentTimeMillis() % 10000;

        for (var entry : bySupplier.entrySet()) {
            String supId = "UNASSIGNED".equals(entry.getKey()) ? null : entry.getKey();
            Supplier sup = supId == null ? null : suppliers.get(supId);
            String partnerName = sup != null ? sup.name() : "Direct Replenishment Vendor";
            int leadDays = sup != null ? Math.max(1, sup.leadTimeDays()) : 5;

            var lines = new ArrayList<OrderItem>();
            BigDecimal poTotal = BigDecimal.ZERO;
            String whId = null;
            for (var d : entry.getValue()) {
                if (whId == null) {
                    whId = d.product().warehouseId();
                }
                lines.add(new OrderItem(0L, "", d.product().id(), d.product().name(), d.qty(), d.unitCost()));
                poTotal = poTotal.add(d.unitCost().multiply(BigDecimal.valueOf(d.qty())));
                skusRestocked++;
            }

            if (executeAutoPo) {
                String poId;
                do {
                    poId = "PO-AUTO-" + (++seedSeq);
                } while (ops.orderExists(poId));
                LocalDate today = LocalDate.now();
                var order = new Order(
                        poId,
                        OrderType.PURCHASE,
                        partnerName,
                        supId,
                        whId,
                        OrderStatus.PENDING,
                        today,
                        today.plusDays(leadDays),
                        "Auto-Pilot EOQ replenishment for " + lines.size() + " low-stock SKU(s)",
                        lines
                );
                ops.saveOrder(order);
                posCreated++;
                totalSpend = totalSpend.add(poTotal);
                log.add("[PO CREATED] " + poId + " -> " + partnerName + " (" + lines.size()
                        + " SKU(s), Tk " + poTotal.setScale(2, RoundingMode.HALF_UP) + ")");
            } else {
                log.add("[PO PROPOSAL] " + partnerName + ": " + lines.size()
                        + " SKU(s), est. Tk " + poTotal.setScale(2, RoundingMode.HALF_UP));
            }
        }

        if (log.isEmpty()) {
            log.add("[HEALTHY] All SKUs are in date and adequately stocked or covered by pending POs.");
        }

        return new AutoPilotReport(
                expiredCount,
                expiredUnits,
                posCreated,
                skusRestocked,
                totalSpend.setScale(2, RoundingMode.HALF_UP),
                log
        );
    }
}
