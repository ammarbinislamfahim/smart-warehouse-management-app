package controller;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

import model.AutoPilotEngine;
import model.Order;
import model.Order.OrderStatus;
import model.Order.OrderType;
import model.OrderItem;
import model.OrderModel;
import model.Product;
import model.ProductModel;
import model.StockMovement;
import model.StockMovementModel;
import model.Supplier;
import model.SupplierModel;
import model.WarehouseAlgorithms;
import model.WarehouseAlgorithms.RestockItem;
import model.WarehouseAlgorithms.RestockPlan;
import view.IntelligenceView;

/**
 * Controller for Smart Ops: ABC/EOQ classification, DP Knapsack restocking,
 * and 2-opt warehouse floor pick-route optimization.
 */
public class IntelligenceController {
    private final ProductModel productModel;
    private final StockMovementModel movementModel;
    private final OrderModel orderModel;
    private final SupplierModel supplierModel;
    private final IntelligenceView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    private List<Product> products = List.of();
    private List<StockMovement> movements = List.of();
    private RestockPlan lastPlan;

    public IntelligenceController(
            ProductModel productModel,
            StockMovementModel movementModel,
            OrderModel orderModel,
            SupplierModel supplierModel,
            IntelligenceView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.productModel = productModel;
        this.movementModel = movementModel;
        this.orderModel = orderModel;
        this.supplierModel = supplierModel;
        this.view = view;
        this.statusCallback = statusCallback;
        this.onDataChanged = onDataChanged;

        wireEvents();
    }

    private void wireEvents() {
        view.recomputeAbcButton.setOnAction(e -> guarded(this::runAbcEoq));
        view.optimizeRestockButton.setOnAction(e -> guarded(this::runDpOptimizer));
        view.createPoFromPlanButton.setOnAction(e -> guarded(this::createPurchaseOrdersFromPlan));
        view.optimizeRouteButton.setOnAction(e -> guarded(this::runPickRouteOptimizer));
        view.dispatchOrderBox.setOnAction(e -> guarded(this::runPickRouteOptimizer));
        view.runAutoPilotButton.setOnAction(e -> guarded(this::runAutoPilot));
    }

    private void runAutoPilot() {
        var report = AutoPilotEngine.run(
                view.autoPoCheck.isSelected(),
                view.quarantineExpiredCheck.isSelected(),
                productModel,
                orderModel,
                movementModel,
                supplierModel
        );
        view.showAutoPilotReport(report);
        onDataChanged.run();
        statusCallback.accept("Auto-Pilot completed: " + report.purchaseOrdersCreated()
                + " PO(s) created, " + report.expiredQuarantined() + " expired SKU(s) quarantined", false);
    }

    public void reload() {
        products = productModel.getAll();
        movements = movementModel.getAllChronological();
        var orders = orderModel.getAll();
        view.setDispatchOrders(orders);

        runAbcEoq();
        runDpOptimizer();
        runPickRouteOptimizer();
    }

    public void runAbcEoq() {
        BigDecimal orderCost = InventoryController.parseMoney(view.orderingCostField.getText(), "Ordering cost", false);
        double holdingPct;
        try {
            holdingPct = Double.parseDouble(view.holdingRateField.getText().trim()) / 100.0;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Holding rate must be a percentage number like 20");
        }
        if (!Double.isFinite(holdingPct) || holdingPct <= 0 || holdingPct > 2.0) {
            throw new IllegalArgumentException("Holding rate must be between 1% and 200%");
        }
        var rows = WarehouseAlgorithms.analyzeAbcAndEoq(products, movements, orderCost, holdingPct);
        view.showAbcRows(rows);
    }

    public void runDpOptimizer() {
        BigDecimal budget = InventoryController.parseMoney(view.budgetField.getText(), "Procurement budget", false);
        lastPlan = WarehouseAlgorithms.optimizeRestock(products, budget);
        view.showRestockPlan(lastPlan);
    }

    private void createPurchaseOrdersFromPlan() {
        if (lastPlan == null || lastPlan.items().isEmpty()) {
            throw new IllegalArgumentException("Run the DP optimizer first so at least one SKU is selected");
        }

        Map<String, Supplier> supplierById = supplierModel.getAll().stream()
                .collect(Collectors.toMap(Supplier::id, s -> s));

        Map<String, List<RestockItem>> bySupplier = new LinkedHashMap<>();
        for (var item : lastPlan.items()) {
            String key = item.product().supplierId() == null ? "GENERAL" : item.product().supplierId();
            bySupplier.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
        }

        int created = 0;
        String dateStamp = LocalDate.now().toString().replace("-", "");
        for (var entry : bySupplier.entrySet()) {
            String supId = "GENERAL".equals(entry.getKey()) ? null : entry.getKey();
            var sup = supId == null ? null : supplierById.get(supId);
            String partner = sup != null ? sup.name() : "General Wholesale";
            int leadDays = sup != null ? Math.max(1, sup.leadTimeDays()) : 5;
            String whId = entry.getValue().getFirst().product().warehouseId();

            String poId;
            do {
                poId = "PO-DP-" + dateStamp.substring(4) + "-" + (100 + (int) (Math.random() * 899));
            } while (orderModel.exists(poId));
            final String generatedOrderId = poId;

            var orderItems = entry.getValue().stream()
                    .map(r -> new OrderItem(0, generatedOrderId, r.product().id(), r.product().name(), r.recommendedQty(), r.unitCost()))
                    .toList();

            var po = new Order(
                    generatedOrderId,
                    OrderType.PURCHASE,
                    partner,
                    supId,
                    whId,
                    OrderStatus.PENDING,
                    LocalDate.now(),
                    LocalDate.now().plusDays(leadDays),
                    "Generated by 0/1 Knapsack DP optimizer",
                    orderItems
            );
            orderModel.save(po);
            created++;
        }

        onDataChanged.run();
        statusCallback.accept("Created " + created + " Purchase Order(s) from optimal DP restock plan", false);
    }

    private void runPickRouteOptimizer() {
        var order = view.dispatchOrderBox.getValue();
        Map<String, Product> productMap = products.stream()
                .collect(Collectors.toMap(Product::id, p -> p));
        var items = order == null ? List.<OrderItem>of() : order.items();
        var route = WarehouseAlgorithms.optimizePickRoute(items, productMap);
        view.showPickRoute(route, products, productMap);
    }

    private void guarded(Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            statusCallback.accept(e.getMessage(), true);
        } catch (IllegalStateException e) {
            var cause = e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : "";
            statusCallback.accept("Database error: " + e.getMessage() + cause, true);
        }
    }
}
