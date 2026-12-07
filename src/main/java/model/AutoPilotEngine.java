package model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import model.Order.OrderStatus;
import model.Order.OrderType;
import model.StockMovement.MovementType;

/**
 * Rule-based autonomous warehouse Auto-Pilot engine:
 * - Audits expired batches for FEFO quarantine write-off
 * - Detects uncovered low-stock SKUs and generates EOQ-aligned Purchase Orders
 */
public final class AutoPilotEngine {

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

    public static AutoPilotReport run(
            boolean executeAutoPo,
            boolean quarantineExpired,
            ProductModel productModel,
            OrderModel orderModel,
            StockMovementModel movementModel,
            SupplierModel supplierModel
    ) {
        var products = productModel.getAll();
        var orders = orderModel.getAll();
        var suppliers = supplierModel.getAll().stream()
                .collect(Collectors.toMap(Supplier::id, s -> s));

        // SKUs already covered by a PENDING inbound PO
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

        // 1. FEFO Expiry Quarantine pass
        for (var p : products) {
            if (p.isExpired() && p.quantity() > 0) {
                if (quarantineExpired) {
                    var saved = movementModel.recordMovement(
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

        // 2. Uncovered Low-Stock Auto-PO pass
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
                            + "/" + p.reorderLevel() + "), already covered by pending PO");
                    continue;
                }
                int target = Math.max(p.reorderLevel() * 2, 16);
                int orderQty = Math.max(4, target - p.quantity());
                BigDecimal unitCost = p.costPrice().compareTo(BigDecimal.ZERO) > 0
                        ? p.costPrice()
                        : p.price().multiply(new BigDecimal("0.70")).setScale(2, RoundingMode.HALF_UP);
                String supKey = p.supplierId() == null ? "GENERAL" : p.supplierId();
                bySupplier.computeIfAbsent(supKey, k -> new ArrayList<>())
                        .add(new DraftLine(p, orderQty, unitCost));
                if (!executeAutoPo) {
                    log.add("[PO RECOMMENDED] " + p.id() + " (" + p.name() + "): order "
                            + orderQty + " " + p.unit() + " @ Tk " + unitCost);
                }
            }
        }

        int posCreated = 0;
        int skusOrdered = 0;
        BigDecimal totalSpend = BigDecimal.ZERO;

        if (executeAutoPo && !bySupplier.isEmpty()) {
            String stamp = LocalDate.now().toString().replace("-", "").substring(4);
            for (var entry : bySupplier.entrySet()) {
                String supId = "GENERAL".equals(entry.getKey()) ? null : entry.getKey();
                var sup = supId == null ? null : suppliers.get(supId);
                String partner = sup != null ? sup.name() : "General Wholesale";
                int lead = sup != null ? Math.max(1, sup.leadTimeDays()) : 5;
                String whId = entry.getValue().getFirst().product().warehouseId();

                String poId;
                do {
                    poId = "PO-AUTO-" + stamp + "-" + (100 + (int) (Math.random() * 899));
                } while (orderModel.exists(poId));
                final String finalId = poId;

                var items = entry.getValue().stream()
                        .map(d -> new OrderItem(0, finalId, d.product().id(), d.product().name(), d.qty(), d.unitCost()))
                        .toList();

                var po = new Order(
                        finalId, OrderType.PURCHASE, partner, supId, whId,
                        OrderStatus.PENDING, LocalDate.now(), LocalDate.now().plusDays(lead),
                        "Autonomous Auto-Pilot replenishment", items
                );
                orderModel.save(po);
                posCreated++;
                skusOrdered += items.size();
                totalSpend = totalSpend.add(po.totalAmount());
                log.add("[PO CREATED] " + finalId + " -> " + partner + " (" + items.size()
                        + " SKU, Tk " + po.totalAmount() + ")");
            }
        }

        if (log.isEmpty()) {
            log.add("[ALL CLEAR] Every active SKU is stocked above reorder level with zero uncovered risks");
        }

        return new AutoPilotReport(
                expiredCount,
                expiredUnits,
                posCreated,
                skusOrdered,
                totalSpend.setScale(2, RoundingMode.HALF_UP),
                log
        );
    }
}
