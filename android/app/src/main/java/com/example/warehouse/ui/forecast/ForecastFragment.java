package com.example.warehouse.ui.forecast;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseSimulation;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.slider.Slider;
import com.google.android.material.snackbar.Snackbar;

/**
 * Forecast Lab fragment running 500-trial Monte Carlo stochastic demand & supply shock simulations.
 */
public class ForecastFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private Spinner skuSp;
    private Slider surgeSlider;
    private Slider delaySlider;
    private TextView surgeLbl;
    private TextView delayLbl;
    private TextView summaryTv;
    private ForecastFanChartView fanChart;
    private List<Product> products = new ArrayList<>();
    private int manualRunCount = 0;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_forecast, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        skuSp = view.findViewById(R.id.sp_fc_sku);
        surgeSlider = view.findViewById(R.id.sl_fc_surge);
        delaySlider = view.findViewById(R.id.sl_fc_delay);
        surgeLbl = view.findViewById(R.id.tv_fc_surge_lbl);
        delayLbl = view.findViewById(R.id.tv_fc_delay_lbl);
        summaryTv = view.findViewById(R.id.tv_fc_summary);
        fanChart = view.findViewById(R.id.fc_fan_chart);
        MaterialButton runBtn = view.findViewById(R.id.btn_run_forecast);

        surgeSlider.addOnChangeListener((s, v, fromUser) -> {
            surgeLbl.setText(String.format(Locale.US, "Demand Surge: +%.0f%%", v));
            if (fromUser) runSimulation(false);
        });
        delaySlider.addOnChangeListener((s, v, fromUser) -> {
            delayLbl.setText(String.format(Locale.US, "Supplier Delay: +%.0f days", v));
            if (fromUser) runSimulation(false);
        });
        skuSp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) { runSimulation(false); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        runBtn.setOnClickListener(v -> runSimulation(true));

        refreshData();
    }

    @Override
    public void refreshData() {
        if (repo == null) return;
        products = repo.getAllProducts();
        var labels = new ArrayList<String>();
        int defaultIdx = 0;
        for (int i = 0; i < products.size(); i++) {
            Product p = products.get(i);
            labels.add(p.id() + " · " + p.name() + " (" + p.quantity() + ")");
            if (defaultIdx == 0 && !p.isExpired() && p.quantity() > p.reorderLevel()) {
                defaultIdx = i;
            }
        }
        skuSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));
        if (!products.isEmpty()) {
            skuSp.setSelection(defaultIdx);
        }
        runSimulation(false);
    }

    private void runSimulation(boolean manualTrigger) {
        if (products.isEmpty()) return;
        if (manualTrigger) {
            manualRunCount++;
        }
        Product p = products.get(Math.max(0, skuSp.getSelectedItemPosition()));
        var supMap = new HashMap<String, Supplier>();
        for (var s : repo.getAllSuppliers()) supMap.put(s.id(), s);
        int leadDays = (p.supplierId() != null && supMap.containsKey(p.supplierId()))
                ? supMap.get(p.supplierId()).leadTimeDays() : 5;

        long seed = 2026L + (manualTrigger ? manualRunCount * 97L : 0L);
        var res = WarehouseSimulation.simulateForecast(
                p,
                repo.getAllMovementsChronological(),
                leadDays,
                surgeSlider.getValue() / 100.0,
                Math.round(delaySlider.getValue()),
                21,
                500,
                seed
        );

        String runLabel = manualRunCount > 0 ? " · Run #" + manualRunCount : "";
        summaryTv.setText(String.format(Locale.US,
                "SKU: %s (%s)%s\nEffective Lead: %d days · Avg Demand: %.1f/day\nLead Stockout Risk: %.1f%% · Day-21 Median: %d units\n21-Day Revenue at Risk: Tk %s",
                p.id(), p.name(), runLabel, res.effectiveLeadDays(), res.avgDailyDemand(),
                res.stockoutProbabilityPct(), res.medianStockAtHorizon(),
                res.revenueAtRiskTk().toPlainString()));
        fanChart.setForecast(res.bands(), p.reorderLevel(), res.effectiveLeadDays());
        if (manualTrigger && getView() != null) {
            Snackbar.make(getView(), String.format(Locale.US,
                    "Completed 500 trials (#%d) for %s · Day-21 Median: %d %s",
                    manualRunCount, p.id(), res.medianStockAtHorizon(), p.unit()), Snackbar.LENGTH_SHORT).show();
        }
    }
}
