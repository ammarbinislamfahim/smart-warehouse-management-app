package com.example.warehouse.ui.overview;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.MainActivity.NavSection;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;

/**
 * Executive Overview dashboard displaying connection status, KPIs, stock health & capacity charts, and quick actions.
 */
public class OverviewFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private TextView connStatusTv;
    private TextView connSubTv;
    private MaterialButton connToggleBtn;
    private MaterialButton connSyncBtn;
    private TextView kpiSkus;
    private TextView kpiValue;
    private TextView kpiAlerts;
    private TextView kpiOrders;
    private TextView feedText;
    private StockChartsView chartsView;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_overview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        connStatusTv = view.findViewById(R.id.tv_conn_status);
        connSubTv = view.findViewById(R.id.tv_conn_sub);
        connToggleBtn = view.findViewById(R.id.btn_conn_toggle);
        connSyncBtn = view.findViewById(R.id.btn_conn_sync);
        kpiSkus = view.findViewById(R.id.tv_kpi_skus);
        kpiValue = view.findViewById(R.id.tv_kpi_value);
        kpiAlerts = view.findViewById(R.id.tv_kpi_alerts);
        kpiOrders = view.findViewById(R.id.tv_kpi_orders);
        feedText = view.findViewById(R.id.tv_overview_feed);
        chartsView = view.findViewById(R.id.stock_charts_view);

        connToggleBtn.setOnClickListener(v -> handleConnectionToggle());
        connSyncBtn.setOnClickListener(v -> {
            if (repo.isServerMode()) {
                connSyncBtn.setEnabled(false);
                repo.syncFromServerAsync((ok, err) -> {
                    if (!isAdded()) return;
                    connSyncBtn.setEnabled(true);
                    if (err != null) {
                        Snackbar.make(view, "Server offline: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                        updateConnectionBanner(false, true);
                    } else {
                        Snackbar.make(view, "Synced with laptop server", Snackbar.LENGTH_SHORT).show();
                        if (getActivity() instanceof MainActivity act) act.refreshAll();
                        else refreshData();
                    }
                });
            } else if (getActivity() instanceof MainActivity act) {
                act.navigateToSection(NavSection.SECURITY_API, null);
            }
        });

        MaterialButton autoPilotBtn = view.findViewById(R.id.btn_quick_autopilot);
        MaterialButton verifyBtn = view.findViewById(R.id.btn_quick_verify);

        autoPilotBtn.setOnClickListener(v -> {
            autoPilotBtn.setEnabled(false);
            repo.runAutoPilotAsync(true, true, (report, err) -> {
                if (!isAdded()) return;
                autoPilotBtn.setEnabled(true);
                if (err != null) {
                    if (getView() != null) Snackbar.make(getView(), "Auto-Pilot failed: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                    return;
                }
                if (getActivity() instanceof MainActivity act) {
                    act.refreshAll();
                } else {
                    refreshData();
                }
                new AlertDialog.Builder(requireContext())
                        .setTitle("Auto-Pilot Completed")
                        .setMessage(String.format(Locale.US,
                                "Expired Quarantined: %d (%d units)\nPurchase Orders Created: %d (%d SKUs)\nTotal PO Spend: Tk %s\n\n%s",
                                report.expiredQuarantined(), report.expiredUnitsRemoved(),
                                report.purchaseOrdersCreated(), report.skusRestocked(),
                                report.totalPoSpendTk().toPlainString(),
                                String.join("\n", report.decisionLog())))
                        .setPositiveButton("OK", null)
                        .show();
            });
        });

        verifyBtn.setOnClickListener(v -> {
            var integrity = repo.verifyLedgerIntegrity();
            Snackbar.make(view, integrity.detail(), Snackbar.LENGTH_LONG).show();
        });

        refreshData();
    }

    @Override
    public void refreshData() {
        if (repo == null || getView() == null) return;
        refreshConnectionState();
        var products = repo.getAllProducts();
        var warehouses = repo.getAllWarehouses();
        var unitsByWh = repo.getUnitsByWarehouse();
        var orders = repo.getAllOrders();
        var recent = repo.getRecentMovements(5);
        var integrity = repo.verifyLedgerIntegrity();

        long totalUnits = 0;
        BigDecimal totalValue = BigDecimal.ZERO;
        int low = 0;
        int expired = 0;
        for (var p : products) {
            totalUnits += p.quantity();
            totalValue = totalValue.add(p.stockValue());
            if (p.isLowStock()) low++;
            if (p.isExpired()) expired++;
        }
        int pendingOrders = 0;
        for (var o : orders) {
            if (o.status() == OrderStatus.PENDING) pendingOrders++;
        }

        kpiSkus.setText(products.size() + " / " + totalUnits);
        kpiValue.setText("Tk " + totalValue.setScale(0, RoundingMode.HALF_UP).toPlainString());
        kpiAlerts.setText(low + " / " + expired);
        kpiOrders.setText(String.valueOf(pendingOrders));
        chartsView.setData(products, warehouses, unitsByWh);

        var sb = new StringBuilder();
        for (var m : recent) {
            sb.append(String.format(Locale.US, "%-5s %-12s %+4d -> %-3d\n",
                    m.productId(), m.type().label(), m.quantityDelta(), m.quantityAfter()));
        }
        if (recent.isEmpty()) {
            sb.append("No movements recorded yet.");
        }
        feedText.setText(sb.toString().trim());
    }

    private void handleConnectionToggle() {
        if (repo.isServerMode()) {
            repo.disconnectServer();
            updateConnectionBanner(false, false);
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            if (getView() != null) {
                Snackbar.make(getView(), "Switched to Offline (Standalone Mode)", Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        String savedUrl = repo.getServerUrl();
        if (savedUrl.isEmpty()) {
            if (getActivity() instanceof MainActivity act) {
                act.navigateToSection(NavSection.SECURITY_API, null);
            }
            return;
        }
        connToggleBtn.setEnabled(false);
        connStatusTv.setText("Connecting to laptop server...");
        repo.connectToServerAsync(savedUrl, (health, err) -> {
            if (!isAdded()) return;
            connToggleBtn.setEnabled(true);
            if (err != null) {
                updateConnectionBanner(false, true);
                if (getView() != null) {
                    Snackbar.make(getView(), "Server unreachable: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                }
            } else {
                if (getActivity() instanceof MainActivity act) act.refreshAll();
                else refreshData();
                if (getView() != null) {
                    Snackbar.make(getView(), "Online · Synced with " + savedUrl, Snackbar.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void refreshConnectionState() {
        if (!repo.isServerMode()) {
            updateConnectionBanner(false, false);
            return;
        }
        connStatusTv.setText("Checking laptop server...");
        connSubTv.setText(repo.getServerUrl());
        connToggleBtn.setText("Go Offline");
        connSyncBtn.setText("Sync");
        repo.checkServerReachableAsync((reachable, err) -> {
            if (!isAdded()) return;
            updateConnectionBanner(Boolean.TRUE.equals(reachable), err != null);
        });
    }

    private void updateConnectionBanner(boolean online, boolean failedCheck) {
        if (connStatusTv == null || repo == null) return;
        if (repo.isServerMode()) {
            if (online) {
                connStatusTv.setText("ONLINE · Connected to Server");
                connStatusTv.setTextColor(0xFF059669);
                connSubTv.setText(repo.getServerUrl());
            } else if (failedCheck) {
                connStatusTv.setText("OFFLINE · Server Unreachable");
                connStatusTv.setTextColor(0xFFD97706);
                connSubTv.setText("Tap Sync to retry (" + repo.getServerUrl() + ")");
            } else {
                connStatusTv.setText("ONLINE · Synced with Server");
                connStatusTv.setTextColor(0xFF059669);
                connSubTv.setText(repo.getServerUrl());
            }
            connToggleBtn.setText("Go Offline");
            connSyncBtn.setText("Sync");
        } else {
            connStatusTv.setText(failedCheck ? "OFFLINE · Server Unreachable" : "OFFLINE · Standalone Mode");
            connStatusTv.setTextColor(failedCheck ? 0xFFDC2626 : 0xFF64748B);
            connSubTv.setText(repo.getServerUrl().isEmpty()
                    ? "Tap Setup to connect to laptop server"
                    : "Saved server: " + repo.getServerUrl());
            connToggleBtn.setText("Go Online");
            connSyncBtn.setText("Setup");
        }
    }
}
