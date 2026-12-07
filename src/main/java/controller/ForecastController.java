package controller;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import model.Product;
import model.ProductModel;
import model.StockMovement;
import model.StockMovementModel;
import model.Supplier;
import model.SupplierModel;
import model.WarehouseSimulation;
import model.WarehouseSimulation.ForecastResult;
import view.ForecastView;

/**
 * Controller for the Monte Carlo Stochastic Forecast & Supply-Crisis Stress Lab.
 */
public class ForecastController {
    private final ProductModel productModel;
    private final StockMovementModel movementModel;
    private final SupplierModel supplierModel;
    private final ForecastView view;

    private List<Product> products = List.of();
    private List<StockMovement> movements = List.of();
    private Map<String, Integer> leadDaysBySupplier = Map.of();

    public ForecastController(
            ProductModel productModel,
            StockMovementModel movementModel,
            SupplierModel supplierModel,
            ForecastView view
    ) {
        this.productModel = productModel;
        this.movementModel = movementModel;
        this.supplierModel = supplierModel;
        this.view = view;

        wireEvents();
    }

    private void wireEvents() {
        view.skuSelector.setOnAction(e -> recompute());
        view.demandSurgeSlider.valueProperty().addListener((o, a, b) -> recompute());
        view.supplierDelaySlider.valueProperty().addListener((o, a, b) -> recompute());
    }

    public void reload() {
        products = productModel.getAll();
        movements = movementModel.getAllChronological();
        leadDaysBySupplier = supplierModel.getAll().stream()
                .collect(Collectors.toMap(Supplier::id, Supplier::leadTimeDays));
        view.setSkuOptions(products);
        recompute();
    }

    private void recompute() {
        if (products.isEmpty()) {
            view.showResults(null, List.of());
            return;
        }
        double surgePct = view.demandSurgeSlider.getValue() / 100.0;
        int delayDays = (int) Math.round(view.supplierDelaySlider.getValue());

        var allRisks = new ArrayList<ForecastResult>(products.size());
        ForecastResult selectedResult = null;
        Product selectedSku = view.skuSelector.getValue();

        for (var p : products) {
            int baseLead = p.supplierId() == null ? 5 : leadDaysBySupplier.getOrDefault(p.supplierId(), 5);
            var res = WarehouseSimulation.simulateForecast(
                    p, movements, baseLead, surgePct, delayDays, 30, 1000, 42L);
            allRisks.add(res);
            if (selectedSku != null && p.id().equals(selectedSku.id())) {
                selectedResult = res;
            }
        }

        allRisks.sort(Comparator.comparingDouble(ForecastResult::stockoutProbabilityPct)
                .thenComparing(ForecastResult::revenueAtRiskTk)
                .reversed());

        if (selectedResult == null && !allRisks.isEmpty()) {
            selectedResult = allRisks.getFirst();
        }
        view.showResults(selectedResult, allRisks);
    }
}
