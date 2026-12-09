package com.example.warehouse.ui.twin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import java.util.ArrayList;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.MainActivity.NavSection;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;

/**
 * Interactive warehouse rack/bin Floor Twin fragment with warehouse filter chips and bin action sheet.
 */
public class FloorTwinFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private ChipGroup chipGroup;
    private FloorTwinCanvasView canvasView;
    private String selectedWarehouseId = "ALL";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_floor_twin, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        chipGroup = view.findViewById(R.id.cg_twin_warehouses);
        canvasView = view.findViewById(R.id.floor_twin_canvas);
        canvasView.setOnBinSelectedListener(this::showBinSheet);
        buildWarehouseChips();
        refreshData();
    }

    private void buildWarehouseChips() {
        chipGroup.removeAllViews();
        addChip("ALL", "All Hubs", true);
        for (var wh : repo.getAllWarehouses()) {
            addChip(wh.id(), wh.id(), false);
        }
    }

    private void addChip(String whId, String label, boolean checked) {
        Chip chip = new Chip(requireContext());
        chip.setText(label);
        chip.setCheckable(true);
        chip.setChecked(checked);
        chip.setOnClickListener(v -> {
            selectedWarehouseId = whId;
            refreshData();
        });
        chipGroup.addView(chip);
    }

    @Override
    public void refreshData() {
        if (repo == null || canvasView == null) return;
        var all = repo.getAllProducts();
        var filtered = new ArrayList<Product>();
        for (var p : all) {
            if ("ALL".equals(selectedWarehouseId) || selectedWarehouseId.equalsIgnoreCase(p.warehouseId())) {
                filtered.add(p);
            }
        }
        canvasView.setProducts(filtered);
    }

    private void showBinSheet(Product p) {
        var sheet = new BottomSheetDialog(requireContext());
        View content = LayoutInflater.from(requireContext()).inflate(R.layout.bottom_sheet_bin, null);
        TextView title = content.findViewById(R.id.tv_bin_title);
        TextView meta = content.findViewById(R.id.tv_bin_meta);
        MaterialButton restockBtn = content.findViewById(R.id.btn_bin_restock);
        MaterialButton writeOffBtn = content.findViewById(R.id.btn_bin_writeoff);
        MaterialButton inspectBtn = content.findViewById(R.id.btn_bin_inspect);

        title.setText(p.binLocation() + " · " + p.id() + " (" + p.name() + ")");
        meta.setText(String.format(Locale.US,
                "Warehouse: %s\nCategory: %s\nStock: %d %s (Reorder <= %d)\nExpiry: %s (%s)\nUnit Price: Tk %s",
                p.warehouseId() == null ? "Unassigned" : p.warehouseId(),
                p.category(), p.quantity(), p.unit(), p.reorderLevel(),
                p.expiryDate(), p.status(), p.price().toPlainString()));

        restockBtn.setOnClickListener(v -> {
            restockBtn.setEnabled(false);
            repo.recordMovementAsync(p.id(), MovementType.RECEIPT, 10, "TWIN-RESTOCK",
                    "Quick restock from Floor Twin", repo.operatorName(), (saved, err) -> {
                        if (!isAdded()) return;
                        restockBtn.setEnabled(true);
                        if (err != null) {
                            Snackbar.make(requireView(), "Error: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                            return;
                        }
                        sheet.dismiss();
                        if (getActivity() instanceof MainActivity act) act.refreshAll();
                        Snackbar.make(requireView(), "Restocked +10 units of " + p.id(), Snackbar.LENGTH_SHORT).show();
                    });
        });

        writeOffBtn.setEnabled(p.quantity() > 0);
        writeOffBtn.setOnClickListener(v -> {
            writeOffBtn.setEnabled(false);
            repo.recordMovementAsync(p.id(), MovementType.EXPIRED_WRITEOFF, p.quantity(), "TWIN-WRITEOFF",
                    "Quarantine write-off from Floor Twin", repo.operatorName(), (saved, err) -> {
                        if (!isAdded()) return;
                        writeOffBtn.setEnabled(true);
                        if (err != null) {
                            Snackbar.make(requireView(), "Error: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                            return;
                        }
                        sheet.dismiss();
                        if (getActivity() instanceof MainActivity act) act.refreshAll();
                        Snackbar.make(requireView(), "Wrote off " + p.quantity() + " units of " + p.id(), Snackbar.LENGTH_SHORT).show();
                    });
        });

        inspectBtn.setOnClickListener(v -> {
            sheet.dismiss();
            if (getActivity() instanceof MainActivity act) {
                act.navigateToSection(NavSection.INVENTORY, p.id());
            }
        });

        sheet.setContentView(content);
        sheet.show();
    }
}
