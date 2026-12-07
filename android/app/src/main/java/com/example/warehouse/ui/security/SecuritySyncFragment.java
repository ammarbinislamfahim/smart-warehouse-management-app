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
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;

/**
 * Security Radar (Z-score anomalies + SHA-256 chain) and optional LAN HTTP Scanner client.
 */
public class SecuritySyncFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private final LanHttpClient lanClient = new LanHttpClient();
    private TextView alertsTv;
    private EditText lanUrlEt;
    private Spinner skuSp;
    private Spinner typeSp;
    private EditText qtyEt;
    private TextView lanRespTv;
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
        MaterialButton scanBtn = view.findViewById(R.id.btn_sec_scan);
        lanUrlEt = view.findViewById(R.id.et_lan_url);
        skuSp = view.findViewById(R.id.sp_lan_sku);
        typeSp = view.findViewById(R.id.sp_lan_type);
        qtyEt = view.findViewById(R.id.et_lan_qty);
        lanRespTv = view.findViewById(R.id.tv_lan_resp);
        MaterialButton pingBtn = view.findViewById(R.id.btn_lan_ping);
        MaterialButton sendBtn = view.findViewById(R.id.btn_lan_send);

        typeSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item,
                new MovementType[]{MovementType.RECEIPT, MovementType.DISPATCH, MovementType.ADJUSTMENT}));

        scanBtn.setOnClickListener(v -> refreshData());
        pingBtn.setOnClickListener(v -> {
            lanRespTv.setText("Contacting desktop server...");
            lanClient.get(lanUrlEt.getText().toString(), "/api/analytics", res -> lanRespTv.setText(res));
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
            lanRespTv.setText("Transmitting HTTP scan...");
            lanClient.postScan(lanUrlEt.getText().toString(), p.id(), t.name(), qty, res -> lanRespTv.setText(res));
        });

        refreshData();
    }

    @Override
    public void refreshData() {
        if (repo == null || alertsTv == null) return;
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
