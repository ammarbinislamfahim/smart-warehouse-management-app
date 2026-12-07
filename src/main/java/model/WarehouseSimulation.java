package model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import model.StockMovement.MovementType;
import model.StockMovementModel.IntegrityReport;

/**
 * Pure-Java computational intelligence engine:
 * 1) Monte Carlo stochastic demand & supply-crisis simulator (P10/P50/P90 fan bands)
 * 2) Statistical Z-score anomaly & fraud detector
 * 3) Natural-language Warehouse Copilot intent & entity parser
 */
public final class WarehouseSimulation {

    public record DayBand(int day, int p10, int p50, int p90) {
    }

    public record ForecastResult(
            Product product,
            int horizonDays,
            int trials,
            int effectiveLeadDays,
            double avgDailyDemand,
            double stockoutProbabilityPct,
            int medianStockAtHorizon,
            BigDecimal revenueAtRiskTk,
            List<DayBand> bands
    ) {
    }

    public record AnomalyAlert(
            String severity,
            String category,
            String subjectId,
            String summary,
            String recommendation
    ) {
    }

    public enum CopilotIntent {
        NAVIGATE,
        QUERY_PRODUCTS,
        STOCK_MOVE,
        DP_RESTOCK,
        PICK_ROUTE,
        VERIFY_INTEGRITY,
        OPEN_SCANNER,
        HELP
    }

    public record CopilotResponse(
            CopilotIntent intent,
            String headline,
            String detail,
            String targetSection,
            String productId,
            String orderId,
            MovementType movementType,
            Integer quantity,
            BigDecimal budget,
            List<Product> matchedProducts
    ) {
    }

    private WarehouseSimulation() {
    }

    // ---------- 1. Monte Carlo Stochastic Demand & Supply-Shock Simulator ----------

    public static ForecastResult simulateForecast(
            Product product,
            List<StockMovement> allMovements,
            int supplierLeadDays,
            double demandSurgePct,
            int supplierDelayDays,
            int horizonDays,
            int trials,
            long seed
    ) {
        int horizon = Math.max(7, Math.min(60, horizonDays));
        int runs = Math.max(200, Math.min(5000, trials));

        var dispatchAmounts = allMovements.stream()
                .filter(m -> m.productId().equals(product.id()) && m.type() == MovementType.DISPATCH)
                .mapToInt(m -> Math.abs(m.quantityDelta()))
                .toArray();

        double baseDailyMean;
        double baseDailyStd;
        if (dispatchAmounts.length > 0) {
            double totalOut = Arrays.stream(dispatchAmounts).sum();
            baseDailyMean = Math.max(0.8, totalOut / 14.0);
            double eventMean = totalOut / dispatchAmounts.length;
            double variance = Arrays.stream(dispatchAmounts)
                    .mapToDouble(v -> Math.pow(v - eventMean, 2))
                    .average().orElse(1.0);
            baseDailyStd = Math.max(0.5, Math.sqrt(variance) / 3.0);
        } else {
            baseDailyMean = Math.max(1.0, product.reorderLevel() / 8.0);
            baseDailyStd = Math.max(0.5, baseDailyMean * 0.45);
        }

        double surgedMean = baseDailyMean * (1.0 + Math.max(0.0, demandSurgePct));
        int effectiveLead = Math.max(1, supplierLeadDays + Math.max(0, supplierDelayDays));

        int[][] matrix = new int[horizon + 1][runs];
        Arrays.fill(matrix[0], product.quantity());

        Random rng = new Random(seed ^ product.id().hashCode());
        int stockoutTrials = 0;
        double totalShortfallUnits = 0.0;

        for (int t = 0; t < runs; t++) {
            int stock = product.quantity();
            boolean hitZero = (stock == 0);
            double shortfall = 0.0;
            for (int day = 1; day <= horizon; day++) {
                double draw = surgedMean + rng.nextGaussian() * baseDailyStd;
                int demand = Math.max(0, (int) Math.round(draw));
                if (demand > stock) {
                    shortfall += (demand - stock);
                    stock = 0;
                    if (day <= effectiveLead) {
                        hitZero = true;
                    }
                } else {
                    stock -= demand;
                }
                if (stock == 0 && day <= effectiveLead) {
                    hitZero = true;
                }
                matrix[day][t] = stock;
            }
            if (hitZero) {
                stockoutTrials++;
            }
            totalShortfallUnits += shortfall;
        }

        var bands = new ArrayList<DayBand>(horizon + 1);
        for (int day = 0; day <= horizon; day++) {
            int[] slice = matrix[day];
            Arrays.sort(slice);
            int p10 = slice[(int) Math.floor(0.10 * (runs - 1))];
            int p50 = slice[(int) Math.floor(0.50 * (runs - 1))];
            int p90 = slice[(int) Math.floor(0.90 * (runs - 1))];
            bands.add(new DayBand(day, p10, p50, p90));
        }

        double stockoutPct = (stockoutTrials * 100.0) / runs;
        double avgShortfall = totalShortfallUnits / runs;
        BigDecimal revenueAtRisk = product.price()
                .multiply(BigDecimal.valueOf(avgShortfall))
                .setScale(2, RoundingMode.HALF_UP);

        return new ForecastResult(
                product,
                horizon,
                runs,
                effectiveLead,
                surgedMean,
                stockoutPct,
                bands.getLast().p50(),
                revenueAtRisk,
                bands
        );
    }

    // ---------- 2. Statistical Z-Score Anomaly & Fraud Radar ----------

    public static List<AnomalyAlert> detectAnomalies(
            List<Product> products,
            List<StockMovement> movements,
            IntegrityReport integrity
    ) {
        var alerts = new ArrayList<AnomalyAlert>();

        if (integrity != null && !integrity.valid()) {
            alerts.add(new AnomalyAlert(
                    "CRITICAL",
                    "Ledger Integrity",
                    "#" + integrity.brokenAtId(),
                    integrity.detail(),
                    "Inspect database audit history immediately"
            ));
        }

        for (var p : products) {
            if (p.costPrice().compareTo(BigDecimal.ZERO) > 0 && p.price().compareTo(p.costPrice()) < 0) {
                alerts.add(new AnomalyAlert(
                        "HIGH",
                        "Negative Margin",
                        p.id(),
                        p.name() + " unit price (Tk " + p.price() + ") is below cost (Tk " + p.costPrice() + ")",
                        "Update unit price in Inventory inspector"
                ));
            }
            if (p.isExpired() && p.quantity() > 0) {
                alerts.add(new AnomalyAlert(
                        "HIGH",
                        "Expired Stock Active",
                        p.id(),
                        p.quantity() + " " + p.unit() + " of " + p.name() + " expired (" + p.status() + ")",
                        "Record EXPIRED_WRITEOFF to quarantine batch"
                ));
            }
            if (p.isOutOfStock()) {
                alerts.add(new AnomalyAlert(
                        "MEDIUM",
                        "Stockout",
                        p.id(),
                        p.name() + " has 0 units in " + (p.warehouseId() == null ? "warehouse" : p.warehouseId()),
                        "Run DP Restock Optimizer or create PO"
                ));
            }
        }

        // Z-score spike detection on outbound dispatches
        var dispatches = movements.stream()
                .filter(m -> m.type() == MovementType.DISPATCH)
                .toList();
        if (dispatches.size() >= 3) {
            double mean = dispatches.stream().mapToInt(m -> Math.abs(m.quantityDelta())).average().orElse(0.0);
            double variance = dispatches.stream()
                    .mapToDouble(m -> Math.pow(Math.abs(m.quantityDelta()) - mean, 2))
                    .average().orElse(0.0);
            double std = Math.sqrt(variance);
            for (var m : dispatches) {
                int qty = Math.abs(m.quantityDelta());
                double z = std > 0.01 ? (qty - mean) / std : 0.0;
                double drainRatio = m.quantityBefore() > 0 ? (qty / (double) m.quantityBefore()) : 0.0;
                if (z >= 1.8 || (qty >= 25 && drainRatio >= 0.70)) {
                    alerts.add(new AnomalyAlert(
                            z >= 2.5 ? "HIGH" : "MEDIUM",
                            "Dispatch Spike",
                            m.productId(),
                            String.format("Move #%d dispatched %d units (z=%.2f, %.0f%% of stock) ref %s",
                                    m.id(), qty, z, drainRatio * 100.0,
                                    m.referenceNo().isEmpty() ? "-" : m.referenceNo()),
                            "Verify authorization with " + m.createdBy()
                    ));
                }
            }
        }

        alerts.sort(Comparator.comparingInt(a -> switch (a.severity()) {
            case "CRITICAL" -> 0;
            case "HIGH" -> 1;
            default -> 2;
        }));
        return alerts;
    }

    // ---------- 3. Natural-Language Warehouse Copilot Parser ----------

    private static final Pattern MOVE_PATTERN = Pattern.compile(
            "\\b(dispatch|ship|remove|receive|restock|add|return)\\s+(\\d+)\\s+(?:of\\s+|units\\s+of\\s+|to\\s+)?([a-zA-Z0-9_-]+)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern BUDGET_PATTERN = Pattern.compile(
            "\\b(?:budget|restock|knapsack|dp)\\D*(\\d+(?:\\.\\d+)?)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ORDER_PATTERN = Pattern.compile("\\b((?:PO|SO)-[A-Z0-9-]+)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern DAYS_PATTERN = Pattern.compile("\\b(?:in|within)\\s+(\\d+)\\s+days?\\b", Pattern.CASE_INSENSITIVE);

    public static CopilotResponse parseCopilotCommand(
            String rawInput,
            List<Product> products,
            List<WarehouseLocation> warehouses,
            List<Order> orders
    ) {
        String q = rawInput == null ? "" : rawInput.trim();
        if (q.isEmpty()) {
            return new CopilotResponse(
                    CopilotIntent.HELP,
                    "Warehouse Copilot ready",
                    "Try: \"show expired in WH-CTG\", \"dispatch 5 of P011\", \"restock budget 35000\", \"open digital twin\", or \"verify ledger\"",
                    null, null, null, null, null, null, List.of()
            );
        }
        String lower = q.toLowerCase();

        if (lower.contains("verify") || lower.contains("sha") || lower.contains("tamper") || lower.contains("integrity")) {
            return new CopilotResponse(
                    CopilotIntent.VERIFY_INTEGRITY,
                    "Verify SHA-256 stock ledger chain",
                    "Walks every ledger entry in MariaDB and checks cryptographic hashes",
                    "LEDGER", null, null, null, null, null, List.of()
            );
        }

        if (lower.contains("scanner") || lower.contains("terminal") || lower.contains("handheld")) {
            return new CopilotResponse(
                    CopilotIntent.OPEN_SCANNER,
                    "Launch Handheld Scanner Terminal",
                    "Opens an independent live HTTP/REST scanner client synced with this workstation",
                    "SECURITY_API", null, null, null, null, null, List.of()
            );
        }

        Matcher moveM = MOVE_PATTERN.matcher(q);
        if (moveM.find()) {
            String verb = moveM.group(1).toLowerCase();
            int qty = Integer.parseInt(moveM.group(2));
            String sku = moveM.group(3).toUpperCase();
            MovementType type = (verb.equals("dispatch") || verb.equals("ship") || verb.equals("remove"))
                    ? MovementType.DISPATCH
                    : (verb.equals("return") ? MovementType.RETURN : MovementType.RECEIPT);
            var matched = products.stream().filter(p -> p.id().equalsIgnoreCase(sku)).toList();
            return new CopilotResponse(
                    CopilotIntent.STOCK_MOVE,
                    type.label() + " " + qty + " units · " + sku,
                    matched.isEmpty() ? "SKU " + sku + " not found in inventory" : "Target: " + matched.getFirst().name() + " (current: " + matched.getFirst().quantity() + ")",
                    "INVENTORY", sku, null, type, qty, null, matched
            );
        }

        Matcher orderM = ORDER_PATTERN.matcher(q);
        if (orderM.find() && (lower.contains("route") || lower.contains("pick") || lower.contains("simulate"))) {
            String orderId = orderM.group(1).toUpperCase();
            return new CopilotResponse(
                    CopilotIntent.PICK_ROUTE,
                    "Simulate pick route for " + orderId,
                    "Opens Digital Twin / Smart Ops route simulation for " + orderId,
                    "DIGITAL_TWIN", null, orderId, null, null, null, List.of()
            );
        }

        Matcher budgetM = BUDGET_PATTERN.matcher(q);
        if (budgetM.find() && (lower.contains("budget") || lower.contains("knapsack") || lower.contains("dp") || lower.contains("optimize"))) {
            BigDecimal budget = new BigDecimal(budgetM.group(1));
            return new CopilotResponse(
                    CopilotIntent.DP_RESTOCK,
                    "Run 0/1 Knapsack DP optimizer with Tk " + budget,
                    "Computes maximum-margin restock plan inside Smart Ops",
                    "INTELLIGENCE", null, null, null, null, budget, List.of()
            );
        }

        if (lower.startsWith("open ") || lower.startsWith("go to ") || lower.contains("3d") || lower.contains("twin")
                || lower.contains("forecast") || lower.contains("monte carlo") || lower.contains("anomaly") || lower.contains("api")) {
            String sec = "OVERVIEW";
            if (lower.contains("twin") || lower.contains("3d")) sec = "DIGITAL_TWIN";
            else if (lower.contains("forecast") || lower.contains("monte")) sec = "FORECAST";
            else if (lower.contains("anomaly") || lower.contains("security") || lower.contains("api")) sec = "SECURITY_API";
            else if (lower.contains("inventory") || lower.contains("stock")) sec = "INVENTORY";
            else if (lower.contains("order")) sec = "ORDERS";
            else if (lower.contains("ledger")) sec = "LEDGER";
            else if (lower.contains("smart") || lower.contains("abc")) sec = "INTELLIGENCE";
            else if (lower.contains("supplier")) sec = "SUPPLIERS";
            else if (lower.contains("warehouse")) sec = "WAREHOUSES";

            return new CopilotResponse(
                    CopilotIntent.NAVIGATE,
                    "Navigate to " + sec.replace('_', ' '),
                    "Switches workspace immediately",
                    sec, null, null, null, null, null, List.of()
            );
        }

        // Otherwise treat as natural-language inventory intelligence query
        String whFilter = warehouses.stream()
                .map(WarehouseLocation::id)
                .filter(id -> lower.contains(id.toLowerCase()))
                .findFirst().orElse(null);

        Matcher daysM = DAYS_PATTERN.matcher(q);
        Integer daysLimit = daysM.find() ? Integer.parseInt(daysM.group(1)) : null;

        var filtered = products.stream().filter(p -> {
            if (whFilter != null && !whFilter.equalsIgnoreCase(p.warehouseId())) {
                return false;
            }
            if (lower.contains("expired")) {
                return p.isExpired();
            }
            if (lower.contains("expiring")) {
                return p.isExpiringSoon();
            }
            if (lower.contains("low")) {
                return p.isLowStock();
            }
            if (lower.contains("out of stock") || lower.contains("empty")) {
                return p.isOutOfStock();
            }
            if (daysLimit != null) {
                return !p.isExpired() && p.daysUntilExpiry() <= daysLimit;
            }
            return p.id().toLowerCase().contains(lower)
                    || p.name().toLowerCase().contains(lower)
                    || p.category().toLowerCase().contains(lower)
                    || lower.contains(p.category().toLowerCase())
                    || lower.contains(p.id().toLowerCase());
        }).toList();

        if (filtered.isEmpty()) {
            filtered = WarehouseAlgorithms.fuzzySuggest(q, products, 5);
        }

        BigDecimal totalVal = filtered.stream().map(Product::stockValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        int totalUnits = filtered.stream().mapToInt(Product::quantity).sum();
        String summary = filtered.size() + " matching SKU(s) · " + totalUnits + " units · Valuation Tk " + totalVal;

        return new CopilotResponse(
                CopilotIntent.QUERY_PRODUCTS,
                summary,
                filtered.isEmpty() ? "No matching SKUs found" : "Select an action or jump to Inventory",
                "INVENTORY",
                filtered.isEmpty() ? null : filtered.getFirst().id(),
                null, null, null, null, filtered
        );
    }
}
