package model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import model.StockMovement.MovementType;

/**
 * Pure-Java CS algorithms for warehouse optimization:
 * ABC Pareto classification, EOQ sizing, 0/1 Knapsack DP restock planning,
 * 2-opt warehouse floor pick-routing, and Levenshtein fuzzy search.
 */
public final class WarehouseAlgorithms {

    public record AbcEoqRow(
            Product product,
            String abcClass,
            double valueSharePercent,
            double cumulativePercent,
            int eoqUnits,
            int daysOfCover,
            BigDecimal expiryRiskTk
    ) {
    }

    public record RestockItem(
            Product product,
            int recommendedQty,
            BigDecimal unitCost,
            BigDecimal totalCost,
            BigDecimal projectedMargin,
            double priorityScore
    ) {
    }

    public record RestockPlan(
            BigDecimal budget,
            BigDecimal totalCost,
            BigDecimal projectedMargin,
            BigDecimal remainingBudget,
            List<RestockItem> items
    ) {
    }

    public record BinCoord(double xMeters, double yMeters, int aisleIndex, int bayIndex) {
    }

    public record PickStop(
            int step,
            String productId,
            String productName,
            String binLocation,
            int quantity,
            BinCoord coord,
            double legMeters
    ) {
    }

    public record PickRouteResult(
            List<PickStop> stops,
            double naiveMeters,
            double optimizedMeters
    ) {
        public double savedPercent() {
            if (naiveMeters <= 0.001) {
                return 0.0;
            }
            return Math.max(0.0, ((naiveMeters - optimizedMeters) / naiveMeters) * 100.0);
        }
    }

    private WarehouseAlgorithms() {
    }

    // ---------- 1. ABC Pareto Classification + EOQ ----------

    public static List<AbcEoqRow> analyzeAbcAndEoq(
            List<Product> products,
            List<StockMovement> movements,
            BigDecimal orderingCostTk,
            double annualHoldingRate
    ) {
        if (products.isEmpty()) {
            return List.of();
        }

        Map<String, Integer> dispatchedByProduct = new HashMap<>();
        for (var m : movements) {
            if (m.type() == MovementType.DISPATCH) {
                dispatchedByProduct.merge(m.productId(), Math.abs(m.quantityDelta()), Integer::sum);
            }
        }

        var sorted = new ArrayList<>(products);
        sorted.sort(Comparator.comparing(Product::stockValue).reversed().thenComparing(Product::id));

        BigDecimal totalValue = sorted.stream()
                .map(Product::stockValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        double runningPct = 0.0;
        var rows = new ArrayList<AbcEoqRow>(sorted.size());
        double s = orderingCostTk.max(BigDecimal.ONE).doubleValue();
        double hRate = Math.max(0.05, annualHoldingRate);

        for (var p : sorted) {
            double share = totalValue.compareTo(BigDecimal.ZERO) > 0
                    ? p.stockValue().multiply(BigDecimal.valueOf(100))
                    .divide(totalValue, 4, RoundingMode.HALF_UP).doubleValue()
                    : 0.0;
            runningPct = Math.min(100.0, runningPct + share);

            String abc;
            if (runningPct <= 80.0 || rows.isEmpty()) {
                abc = "A";
            } else if (runningPct <= 95.0) {
                abc = "B";
            } else {
                abc = "C";
            }

            int observedMonth = dispatchedByProduct.getOrDefault(p.id(), 0);
            int monthlyDemand = Math.max(observedMonth, Math.max(p.reorderLevel(), 6));
            double annualDemand = monthlyDemand * 12.0;
            double unitCost = Math.max(1.0, p.costPrice().compareTo(BigDecimal.ZERO) > 0
                    ? p.costPrice().doubleValue()
                    : p.price().doubleValue() * 0.7);
            double holdingCost = unitCost * hRate;
            int eoq = (int) Math.ceil(Math.sqrt((2.0 * annualDemand * s) / holdingCost));

            double dailyDemand = monthlyDemand / 30.0;
            int daysCover = dailyDemand > 0 ? (int) Math.round(p.quantity() / dailyDemand) : 999;

            BigDecimal expiryRisk = (p.isExpired() || p.isExpiringSoon()) ? p.stockValue() : BigDecimal.ZERO;

            rows.add(new AbcEoqRow(p, abc, share, runningPct, eoq, daysCover, expiryRisk));
        }
        return rows;
    }

    // ---------- 2. 0/1 Knapsack Dynamic Programming Restock Optimizer ----------

    public static RestockPlan optimizeRestock(List<Product> products, BigDecimal budgetTk) {
        if (budgetTk == null || budgetTk.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Procurement budget must be greater than Tk 0");
        }

        var candidates = new ArrayList<RestockItem>();
        for (var p : products) {
            if (p.isExpired()) {
                continue;
            }
            if (p.quantity() <= p.reorderLevel() * 2) {
                BigDecimal unitCost = p.costPrice().compareTo(BigDecimal.ZERO) > 0
                        ? p.costPrice()
                        : p.price().multiply(new BigDecimal("0.70")).setScale(2, RoundingMode.HALF_UP);
                if (unitCost.compareTo(BigDecimal.ZERO) <= 0) {
                    continue;
                }
                int targetStock = Math.max(p.reorderLevel() * 2, 12);
                int qty = Math.max(1, targetStock - p.quantity());
                BigDecimal totalCost = unitCost.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);
                if (totalCost.compareTo(budgetTk) > 0) {
                    continue;
                }
                BigDecimal marginPerUnit = p.price().subtract(unitCost).max(BigDecimal.ONE);
                BigDecimal projectedMargin = marginPerUnit.multiply(BigDecimal.valueOf(qty)).setScale(2, RoundingMode.HALF_UP);

                double urgency = p.isOutOfStock() ? 2.5 : (p.isLowStock() ? 1.8 : 1.0);
                double score = projectedMargin.doubleValue() * urgency;
                candidates.add(new RestockItem(p, qty, unitCost, totalCost, projectedMargin, score));
            }
        }

        if (candidates.isEmpty()) {
            return new RestockPlan(budgetTk, BigDecimal.ZERO, BigDecimal.ZERO, budgetTk, List.of());
        }

        // Discretize budget into <= 2000 DP buckets so exact 0/1 Knapsack runs in <1ms.
        long budgetCents = budgetTk.movePointRight(2).longValue();
        long stepCents = Math.max(100L, (long) Math.ceil(budgetCents / 2000.0));
        int capacity = (int) (budgetCents / stepCents);

        int n = candidates.size();
        int[] weights = new int[n];
        double[] values = new double[n];
        for (int i = 0; i < n; i++) {
            long costCents = candidates.get(i).totalCost().movePointRight(2).longValue();
            weights[i] = Math.max(1, (int) Math.ceil((double) costCents / stepCents));
            values[i] = candidates.get(i).priorityScore();
        }

        double[][] dp = new double[n + 1][capacity + 1];
        for (int i = 1; i <= n; i++) {
            int w = weights[i - 1];
            double v = values[i - 1];
            for (int c = 0; c <= capacity; c++) {
                dp[i][c] = dp[i - 1][c];
                if (w <= c && dp[i - 1][c - w] + v > dp[i][c]) {
                    dp[i][c] = dp[i - 1][c - w] + v;
                }
            }
        }

        var chosen = new ArrayList<RestockItem>();
        int rem = capacity;
        BigDecimal runningCost = BigDecimal.ZERO;
        BigDecimal runningMargin = BigDecimal.ZERO;
        for (int i = n; i >= 1; i--) {
            if (dp[i][rem] != dp[i - 1][rem]) {
                var item = candidates.get(i - 1);
                if (runningCost.add(item.totalCost()).compareTo(budgetTk) <= 0) {
                    chosen.add(item);
                    runningCost = runningCost.add(item.totalCost());
                    runningMargin = runningMargin.add(item.projectedMargin());
                    rem -= weights[i - 1];
                }
            }
        }

        chosen.sort(Comparator.comparingDouble(RestockItem::priorityScore).reversed());
        return new RestockPlan(
                budgetTk,
                runningCost.setScale(2, RoundingMode.HALF_UP),
                runningMargin.setScale(2, RoundingMode.HALF_UP),
                budgetTk.subtract(runningCost).setScale(2, RoundingMode.HALF_UP),
                chosen
        );
    }

    // ---------- 3. Warehouse Pick-Route Optimizer (Aisle-Metric TSP + 2-Opt) ----------

    public static BinCoord parseBinCoord(String binCode) {
        String clean = (binCode == null || binCode.isBlank()) ? "A-01-01" : binCode.trim().toUpperCase();
        char aisleChar = clean.charAt(0);
        int aisle = (aisleChar >= 'A' && aisleChar <= 'Z') ? (aisleChar - 'A' + 1) : 1;
        int bay = 1;
        var parts = clean.split("-");
        if (parts.length >= 2) {
            try {
                bay = Math.max(1, Integer.parseInt(parts[1].replaceAll("\\D", "")));
            } catch (NumberFormatException ignored) {
                bay = 1;
            }
        }
        // Each aisle separated by 4.5m; each bay 3.0m deep into aisle.
        return new BinCoord(aisle * 4.5, bay * 3.0, aisle, bay);
    }

    public static double warehouseDistance(BinCoord a, BinCoord b) {
        if (Math.abs(a.xMeters() - b.xMeters()) < 0.01) {
            return Math.abs(a.yMeters() - b.yMeters());
        }
        // Cross-aisle travel via front (y=0) or back (y=18m) cross-aisle corridor.
        double viaFront = a.yMeters() + Math.abs(a.xMeters() - b.xMeters()) + b.yMeters();
        double aisleLength = 18.0;
        double viaBack = Math.abs(aisleLength - a.yMeters())
                + Math.abs(a.xMeters() - b.xMeters())
                + Math.abs(aisleLength - b.yMeters());
        return Math.min(viaFront, viaBack);
    }

    public static PickRouteResult optimizePickRoute(List<OrderItem> items, Map<String, Product> productMap) {
        if (items.isEmpty()) {
            return new PickRouteResult(List.of(), 0.0, 0.0);
        }

        record RawStop(OrderItem item, Product product, BinCoord coord) {
        }

        var raw = new ArrayList<RawStop>();
        for (var item : items) {
            var prod = productMap.get(item.productId());
            if (prod != null) {
                raw.add(new RawStop(item, prod, parseBinCoord(prod.binLocation())));
            }
        }
        if (raw.isEmpty()) {
            return new PickRouteResult(List.of(), 0.0, 0.0);
        }

        BinCoord dock = new BinCoord(0.0, 0.0, 0, 0);
        double naive = tourDistance(dock, raw.stream().map(RawStop::coord).toList());

        // Nearest-Neighbor initial tour
        int n = raw.size();
        boolean[] used = new boolean[n];
        int[] order = new int[n];
        BinCoord current = dock;
        for (int step = 0; step < n; step++) {
            int bestIdx = -1;
            double bestDist = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                if (!used[i]) {
                    double d = warehouseDistance(current, raw.get(i).coord());
                    if (d < bestDist) {
                        bestDist = d;
                        bestIdx = i;
                    }
                }
            }
            used[bestIdx] = true;
            order[step] = bestIdx;
            current = raw.get(bestIdx).coord();
        }

        // 2-opt local search improvement
        boolean improved = true;
        while (improved && n >= 3) {
            improved = false;
            for (int i = 0; i < n - 1; i++) {
                for (int j = i + 1; j < n; j++) {
                    double before = segmentCost(dock, raw.stream().map(RawStop::coord).toList(), order);
                    reverse(order, i, j);
                    double after = segmentCost(dock, raw.stream().map(RawStop::coord).toList(), order);
                    if (after + 1e-6 < before) {
                        improved = true;
                    } else {
                        reverse(order, i, j);
                    }
                }
            }
        }

        var stops = new ArrayList<PickStop>(n);
        BinCoord prev = dock;
        double totalOpt = 0.0;
        for (int k = 0; k < n; k++) {
            var r = raw.get(order[k]);
            double leg = warehouseDistance(prev, r.coord());
            totalOpt += leg;
            stops.add(new PickStop(
                    k + 1,
                    r.product().id(),
                    r.product().name(),
                    r.product().binLocation(),
                    r.item().quantity(),
                    r.coord(),
                    leg
            ));
            prev = r.coord();
        }
        totalOpt += warehouseDistance(prev, dock);

        return new PickRouteResult(stops, naive, totalOpt);
    }

    private static double tourDistance(BinCoord dock, List<BinCoord> coords) {
        double sum = 0.0;
        BinCoord prev = dock;
        for (var c : coords) {
            sum += warehouseDistance(prev, c);
            prev = c;
        }
        return sum + warehouseDistance(prev, dock);
    }

    private static double segmentCost(BinCoord dock, List<BinCoord> coords, int[] order) {
        double sum = 0.0;
        BinCoord prev = dock;
        for (int idx : order) {
            var c = coords.get(idx);
            sum += warehouseDistance(prev, c);
            prev = c;
        }
        return sum + warehouseDistance(prev, dock);
    }

    private static void reverse(int[] arr, int i, int j) {
        while (i < j) {
            int tmp = arr[i];
            arr[i] = arr[j];
            arr[j] = tmp;
            i++;
            j--;
        }
    }

    // ---------- 4. Levenshtein Fuzzy Search ("Did you mean...?") ----------

    public static int levenshtein(String a, String b) {
        String s1 = a == null ? "" : a.toLowerCase();
        String s2 = b == null ? "" : b.toLowerCase();
        int[] prev = new int[s2.length() + 1];
        int[] curr = new int[s2.length() + 1];
        for (int j = 0; j <= s2.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= s1.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= s2.length(); j++) {
                int cost = (s1.charAt(i - 1) == s2.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[s2.length()];
    }

    public static List<Product> fuzzySuggest(String query, List<Product> products, int limit) {
        if (query == null || query.isBlank() || products.isEmpty()) {
            return List.of();
        }
        String q = query.trim().toLowerCase();
        record Scored(Product product, int distance) {
        }
        return products.stream()
                .map(p -> {
                    int nameDist = levenshtein(q, p.name());
                    int wordDist = java.util.Arrays.stream(p.name().split("\\s+"))
                            .mapToInt(w -> levenshtein(q, w))
                            .min().orElse(nameDist);
                    int idDist = levenshtein(q, p.id());
                    return new Scored(p, Math.min(nameDist, Math.min(wordDist, idDist)));
                })
                .filter(s -> s.distance() <= Math.max(3, q.length() / 2))
                .sorted(Comparator.comparingInt(Scored::distance))
                .limit(limit)
                .map(Scored::product)
                .toList();
    }
}
