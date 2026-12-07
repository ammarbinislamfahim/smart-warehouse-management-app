package com.example.warehouse.ui.smartops;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.WarehouseAlgorithms;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;

/**
 * Smart Ops workspace: ABC Pareto + EOQ, 0/1 Knapsack DP Restock, 2-Opt Pick Routing, and Auto-Pilot.
 */
public class SmartOpsFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private TabLayout tabs;
    private View dpPanel;
    private View routePanel;
    private View autoPanel;
    private EditText budgetEt;
    private Spinner orderSp;
    private MaterialSwitch quarantineSw;
    private MaterialSwitch autoPoSw;
    private TextView outputTv;
    private List<Order> dispatchOrders = new ArrayList<>();
    private int activeTab = 0;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_smart_ops, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        tabs = view.findViewById(R.id.tab_smart_ops);
        dpPanel = view.findViewById(R.id.panel_dp_controls);
        routePanel = view.findViewById(R.id.panel_route_controls);
        autoPanel = view.findViewById(R.id.panel_autopilot_controls);
        budgetEt = view.findViewById(R.id.et_dp_budget);
        orderSp = view.findViewById(R.id.sp_route_order);
        quarantineSw = view.findViewById(R.id.sw_auto_quarantine);
        autoPoSw = view.findViewById(R.id.sw_auto_po);
        outputTv = view.findViewById(R.id.tv_smart_output);

        MaterialButton runDpBtn = view.findViewById(R.id.btn_run_dp);
        MaterialButton runRouteBtn = view.findViewById(R.id.btn_run_route);
        MaterialButton runAutoBtn = view.findViewById(R.id.btn_run_autopilot);

        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                activeTab = tab.getPosition();
                updatePanels();
                renderCurrentTab();
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) {}
            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });

        runDpBtn.setOnClickListener(v -> runDpOptimizer());
        runRouteBtn.setOnClickListener(v -> runTwoOptRoute());
        runAutoBtn.setOnClickListener(v -> {
            runAutoBtn.setEnabled(false);
            repo.runAutoPilotAsync(autoPoSw.isChecked(), quarantineSw.isChecked(), (report, err) -> {
                if (!isAdded()) return;
                runAutoBtn.setEnabled(true);
                if (err != null) {
                    Snackbar.make(view, "Auto-Pilot error: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                    return;
                }
                if (getActivity() instanceof MainActivity act) act.refreshAll();
                else refreshData();
                outputTv.setText(String.format(Locale.US,
                        "AUTO-PILOT REPORT\nQuarantined: %d (%d units)\nPOs Created: %d (%d SKUs)\nTotal PO Spend: Tk %s\n\n%s",
                        report.expiredQuarantined(), report.expiredUnitsRemoved(),
                        report.purchaseOrdersCreated(), report.skusRestocked(),
                        report.totalPoSpendTk().toPlainString(),
                        String.join("\n", report.decisionLog())));
                Snackbar.make(view, "Auto-Pilot pass finished", Snackbar.LENGTH_SHORT).show();
            });
        });

        if (getActivity() instanceof MainActivity act) {
            String b = act.consumePendingBudget();
            String oid = act.consumePendingOrderId();
            if (b != null) {
                budgetEt.setText(b);
                activeTab = 1;
                selectTab(1);
            } else if (oid != null) {
                activeTab = 2;
                selectTab(2);
            }
        }
        refreshData();
    }

    private void selectTab(int index) {
        TabLayout.Tab t = tabs.getTabAt(index);
        if (t != null) t.select();
        updatePanels();
    }

    private void updatePanels() {
        dpPanel.setVisibility(activeTab == 1 ? View.VISIBLE : View.GONE);
        routePanel.setVisibility(activeTab == 2 ? View.VISIBLE : View.GONE);
        autoPanel.setVisibility(activeTab == 3 ? View.VISIBLE : View.GONE);
    }

    @Override
    public void refreshData() {
        if (repo == null) return;
        dispatchOrders.clear();
        var labels = new ArrayList<String>();
        for (var o : repo.getAllOrders()) {
            if (o.type() == OrderType.DISPATCH) {
                dispatchOrders.add(o);
                labels.add(o.id() + " · " + o.partnerName() + " (" + o.items().size() + " lines)");
            }
        }
        orderSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));
        renderCurrentTab();
    }

    private void renderCurrentTab() {
        switch (activeTab) {
            case 0 -> renderAbcEoq();
            case 1 -> runDpOptimizer();
            case 2 -> runTwoOptRoute();
            default -> outputTv.setText("Configure switches above and tap Execute Autonomous Pass.");
        }
    }

    private void renderAbcEoq() {
        var rows = WarehouseAlgorithms.analyzeAbcAndEoq(
                repo.getAllProducts(), repo.getAllMovementsChronological(), new BigDecimal("500"), 0.20);
        var sb = new StringBuilder("ABC PARETO & EOQ SIZING\nSKU   CLS  SHARE%   EOQ   COVER\n");
        sb.append("--------------------------------\n");
        for (var r : rows) {
            sb.append(String.format(Locale.US, "%-5s  %s   %5.1f%%  %4d   %3dd\n",
                    r.product().id(), r.abcClass(), r.valueSharePercent(), r.eoqUnits(), r.daysOfCover()));
        }
        outputTv.setText(sb.toString());
    }

    private void runDpOptimizer() {
        try {
            BigDecimal budget = new BigDecimal(budgetEt.getText().toString().trim());
            var plan = WarehouseAlgorithms.optimizeRestock(repo.getAllProducts(), budget);
            var sb = new StringBuilder(String.format(Locale.US,
                    "0/1 KNAPSACK DP RESTOCK PLAN\nBudget: Tk %s\nTotal Cost: Tk %s\nProjected Margin: Tk %s\nRemaining: Tk %s\n\n",
                    plan.budget().toPlainString(), plan.totalCost().toPlainString(),
                    plan.projectedMargin().toPlainString(), plan.remainingBudget().toPlainString()));
            if (plan.items().isEmpty()) {
                sb.append("No eligible low-stock SKUs fit inside this budget.");
            } else {
                for (var item : plan.items()) {
                    sb.append(String.format(Locale.US, "• %-5s +%-3d %-16s Tk %s (margin +Tk %s)\n",
                            item.product().id(), item.recommendedQty(), item.product().name(),
                            item.totalCost().toPlainString(), item.projectedMargin().toPlainString()));
                }
            }
            outputTv.setText(sb.toString());
        } catch (Exception ex) {
            outputTv.setText("Invalid budget: " + ex.getMessage());
        }
    }

    private void runTwoOptRoute() {
        if (dispatchOrders.isEmpty()) {
            outputTv.setText("No outbound dispatch orders available to route.");
            return;
        }
        Order o = dispatchOrders.get(Math.max(0, orderSp.getSelectedItemPosition()));
        var map = new HashMap<String, Product>();
        for (var p : repo.getAllProducts()) map.put(p.id(), p);
        var route = WarehouseAlgorithms.optimizePickRoute(o.items(), map);
        var sb = new StringBuilder(String.format(Locale.US,
                "2-OPT FLOOR PICK ROUTE · %s\nNaive: %.1f m  ->  Optimized: %.1f m (Saved %.1f%%)\n\n",
                o.id(), route.naiveMeters(), route.optimizedMeters(), route.savedPercent()));
        for (var s : route.stops()) {
            sb.append(String.format(Locale.US, "%d. Bin %-7s · %-5s (%s) × %d  [+%.1fm]\n",
                    s.step(), s.binLocation(), s.productId(), s.productName(), s.quantity(), s.legMeters()));
        }
        outputTv.setText(sb.toString());
    }
}
