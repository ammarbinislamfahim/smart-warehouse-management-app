package com.example.warehouse.ui.security;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.model.WarehouseSimulation;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;

/**
 * Security Radar (Z-score anomalies + ledger integrity) and Laptop Server Sync controls.
 */
public class SecuritySyncFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private final LanHttpClient lanClient = new LanHttpClient();
    private TextView alertsTv;
    private TextView modeStatusTv;
    private EditText lanUrlEt;
    private Spinner skuSp;
    private Spinner typeSp;
    private EditText qtyEt;
    private TextView lanRespTv;
    private MaterialButton disconnectBtn;
    private MaterialButton syncNowBtn;
    private List<Product> products = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_security_sync, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        alertsTv = view.findViewById(R.id.tv_sec_alerts);
        modeStatusTv = view.findViewById(R.id.tv_server_mode_status);
        MaterialButton scanBtn = view.findViewById(R.id.btn_sec_scan);
        lanUrlEt = view.findViewById(R.id.et_lan_url);
        MaterialButton emulatorBtn = view.findViewById(R.id.btn_fill_emulator);
        MaterialButton connectBtn = view.findViewById(R.id.btn_connect_sync);
        syncNowBtn = view.findViewById(R.id.btn_sync_now);
        disconnectBtn = view.findViewById(R.id.btn_disconnect_server);
        skuSp = view.findViewById(R.id.sp_lan_sku);
        typeSp = view.findViewById(R.id.sp_lan_type);
        qtyEt = view.findViewById(R.id.et_lan_qty);
        lanRespTv = view.findViewById(R.id.tv_lan_resp);
        MaterialButton pingBtn = view.findViewById(R.id.btn_lan_ping);
        MaterialButton sendBtn = view.findViewById(R.id.btn_lan_send);

        String savedUrl = repo.getServerUrl();
        lanUrlEt.setText(savedUrl.isEmpty() ? "http://10.0.2.2:8085" : savedUrl);

        typeSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item,
                new MovementType[]{MovementType.RECEIPT, MovementType.DISPATCH, MovementType.ADJUSTMENT}));

        scanBtn.setOnClickListener(v -> refreshData());
        emulatorBtn.setOnClickListener(v -> lanUrlEt.setText("http://10.0.2.2:8085"));

        connectBtn.setOnClickListener(v -> {
            String url = lanUrlEt.getText().toString().trim();
            lanRespTv.setText("Connecting to laptop server...");
            repo.connectToServerAsync(url, (health, err) -> {
                if (!isAdded()) return;
                if (err != null) {
                    lanRespTv.setText("Could not connect: " + err.getMessage());
                } else {
                    lanRespTv.setText("Online · Synced with " + repo.getServerUrl());
                    notifyShellRefresh();
                }
            });
        });

        syncNowBtn.setOnClickListener(v -> {
            lanRespTv.setText("Syncing latest data...");
            repo.syncFromServerAsync((ok, err) -> {
                if (!isAdded()) return;
                if (err != null) {
                    lanRespTv.setText("Server unreachable: " + err.getMessage());
                } else if (Boolean.TRUE.equals(ok)) {
                    lanRespTv.setText("Online · Data up to date (" + repo.getServerUrl() + ")");
                    notifyShellRefresh();
                } else {
                    lanRespTv.setText("Currently in Offline mode. Tap Connect & Sync first.");
                }
            });
        });

        disconnectBtn.setOnClickListener(v -> {
            repo.disconnectServer();
            lanRespTv.setText("Offline · Switched to Standalone mode.");
            updateServerModeBanner();
            if (getActivity() instanceof MainActivity ma) {
                ma.refreshAll();
            }
        });

        pingBtn.setOnClickListener(v -> {
            lanRespTv.setText("Checking server connection...");
            lanClient.get(lanUrlEt.getText().toString(), "/api/health", res -> {
                if (isAdded()) lanRespTv.setText(res);
            });
        });
        sendBtn.setOnClickListener(v -> {
            if (products.isEmpty()) return;
            Product p = products.get(Math.max(0, skuSp.getSelectedItemPosition()));
            MovementType t = (MovementType) typeSp.getSelectedItem();
            int qty;
            try {
                qty = Integer.parseInt(qtyEt.getText().toString().trim());
            } catch (NumberFormatException ex) {
                lanRespTv.setText("Invalid quantity");
                return;
            }
            lanRespTv.setText("Transmitting scan...");
            lanClient.postScan(lanUrlEt.getText().toString(), p.id(), t.name(), qty, res -> {
                if (!isAdded()) return;
                lanRespTv.setText(res);
                if (repo.isServerMode()) {
                    repo.syncFromServerAsync((ok, err) -> {
                        if (isAdded() && err == null && Boolean.TRUE.equals(ok)) {
                            notifyShellRefresh();
                        }
                    });
                }
            });
        });

        refreshData();
    }

    private void notifyShellRefresh() {
        if (getActivity() instanceof MainActivity ma) {
            ma.refreshAll();
        } else {
            refreshData();
        }
    }

    private void updateServerModeBanner() {
        if (repo == null || modeStatusTv == null) return;
        boolean connected = repo.isServerMode();
        modeStatusTv.setText(connected
                ? "Mode: Synced with Laptop Server (" + repo.getServerUrl() + ")"
                : "Mode: Standalone (Offline)");
        syncNowBtn.setEnabled(connected);
        disconnectBtn.setEnabled(connected);
    }

    @Override
    public void refreshData() {
        if (repo == null || alertsTv == null) return;
        updateServerModeBanner();
        products = repo.getAllProducts();
        var labels = new ArrayList<String>();
        for (var p : products) labels.add(p.id() + " · " + p.name());
        skuSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels));

        var integrity = repo.verifyLedgerIntegrity();
        var alerts = WarehouseSimulation.detectAnomalies(products, repo.getAllMovementsChronological(), integrity);
        var sb = new StringBuilder(integrity.detail()).append("\n\n");
        if (alerts.isEmpty()) {
            sb.append("No anomalies detected.");
        } else {
            for (var a : alerts) {
                sb.append(String.format(Locale.US, "[%s] %s (%s)\n%s\n-> %s\n\n",
                        a.severity(), a.category(), a.subjectId(), a.summary(), a.recommendation()));
            }
        }
        alertsTv.setText(sb.toString().trim());
    }
}
