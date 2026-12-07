package com.example.warehouse.ui.ledger;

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
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

/**
 * SHA-256 hash-chained Stock Ledger audit trail workspace.
 */
public class LedgerFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private MovementAdapter adapter;
    private TextView integrityTv;
    private MaterialCardView bannerCard;
    private MovementType selectedType = null;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_ledger, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        integrityTv = view.findViewById(R.id.tv_ledger_integrity);
        bannerCard = view.findViewById(R.id.card_integrity_banner);
        MaterialButton verifyBtn = view.findViewById(R.id.btn_verify_chain);
        Spinner typeSp = view.findViewById(R.id.sp_ledger_type);
        RecyclerView rv = view.findViewById(R.id.rv_movements);
        FloatingActionButton fab = view.findViewById(R.id.fab_add_movement);

        adapter = new MovementAdapter();
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(adapter);

        List<String> filterLabels = new ArrayList<>();
        filterLabels.add("All Movement Types");
        for (var t : MovementType.values()) filterLabels.add(t.label());
        typeSp.setAdapter(new ArrayAdapter<>(requireContext(), android.R.layout.simple_spinner_dropdown_item, filterLabels));
        typeSp.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int pos, long id) {
                selectedType = pos == 0 ? null : MovementType.values()[pos - 1];
                refreshData();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        verifyBtn.setOnClickListener(v -> {
            var report = repo.verifyLedgerIntegrity();
            refreshData();
            Snackbar.make(view, report.detail(), Snackbar.LENGTH_LONG).show();
        });

        fab.setOnClickListener(v -> RecordMovementDialog.show(requireContext(), repo, () -> {
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            else refreshData();
            Snackbar.make(view, "Ledger movement recorded", Snackbar.LENGTH_SHORT).show();
        }, err -> Snackbar.make(view, "Error: " + err, Snackbar.LENGTH_LONG).show()));

        refreshData();
    }

    @Override
    public void refreshData() {
        if (repo == null || adapter == null) return;
        var report = repo.verifyLedgerIntegrity();
        integrityTv.setText(report.detail());
        var ctx = requireContext();
        bannerCard.setCardBackgroundColor(ctx.getColor(report.valid() ? R.color.wm_success_bg : R.color.wm_danger_bg));
        integrityTv.setTextColor(ctx.getColor(report.valid() ? R.color.wm_success : R.color.wm_danger));
        adapter.submitList(repo.searchMovements("", selectedType));
    }
}
