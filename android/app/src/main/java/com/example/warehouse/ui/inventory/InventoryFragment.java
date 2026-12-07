package com.example.warehouse.ui.inventory;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;

/**
 * Inventory CRUD, search, expiry/low-stock filter, and camera/manual Barcode Scanner workspace.
 */
public class InventoryFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private ProductAdapter adapter;
    private EditText searchEt;
    private String currentFilter = "ALL";

    private final ActivityResultLauncher<ScanOptions> barcodeLauncher =
            registerForActivityResult(new ScanContract(), result -> {
                if (result.getContents() != null) {
                    openScannerDialog(result.getContents().trim());
                } else if (getView() != null) {
                    Snackbar.make(getView(), "Scan cancelled; enter SKU manually", Snackbar.LENGTH_SHORT).show();
                    openScannerDialog(null);
                }
            });

    private final ActivityResultLauncher<String> cameraPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    launchZxingCamera();
                } else if (getView() != null) {
                    Snackbar.make(getView(), "Camera permission denied — using manual SKU scanner", Snackbar.LENGTH_SHORT).show();
                    openScannerDialog(null);
                }
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_inventory, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        searchEt = view.findViewById(R.id.et_inventory_search);
        ChipGroup filterGroup = view.findViewById(R.id.cg_inventory_filter);
        MaterialButton scanBtn = view.findViewById(R.id.btn_inventory_scan);
        RecyclerView rv = view.findViewById(R.id.rv_products);
        FloatingActionButton fab = view.findViewById(R.id.fab_add_product);

        adapter = new ProductAdapter(new ProductAdapter.Listener() {
            @Override public void onMoveStock(Product product) { openScannerDialog(product.id()); }
            @Override public void onEdit(Product product) { openProductForm(product); }
            @Override public void onDelete(Product product) { confirmDelete(product); }
        });
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(adapter);

        searchEt.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshData(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        filterGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int id = checkedIds.isEmpty() ? R.id.chip_all : checkedIds.get(0);
            if (id == R.id.chip_low) currentFilter = "LOW";
            else if (id == R.id.chip_expiring) currentFilter = "EXPIRING";
            else if (id == R.id.chip_expired) currentFilter = "EXPIRED";
            else currentFilter = "ALL";
            refreshData();
        });

        scanBtn.setOnClickListener(v -> openScannerDialog(null));
        fab.setOnClickListener(v -> openProductForm(null));

        if (getActivity() instanceof MainActivity act) {
            String focus = act.consumePendingFocusSku();
            if (focus != null && !focus.isEmpty()) {
                searchEt.setText(focus);
            }
        }
        refreshData();
    }

    @Override
    public void refreshData() {
        if (repo == null || adapter == null) return;
        String q = searchEt != null ? searchEt.getText().toString() : "";
        adapter.submitList(repo.searchProducts(q, currentFilter));
    }

    private void openProductForm(Product existing) {
        ProductFormDialog.show(requireContext(), repo, existing, () -> {
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            else refreshData();
            if (getView() != null) Snackbar.make(getView(), "SKU saved", Snackbar.LENGTH_SHORT).show();
        }, err -> {
            if (getView() != null) Snackbar.make(getView(), "Error: " + err, Snackbar.LENGTH_LONG).show();
        });
    }

    private void confirmDelete(Product p) {
        new AlertDialog.Builder(requireContext())
                .setTitle("Delete " + p.id() + "?")
                .setMessage("Remove " + p.name() + " from inventory?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> repo.deleteProductAsync(p.id(), (res, err) -> {
                    if (!isAdded()) return;
                    if (err != null) {
                        if (getView() != null) Snackbar.make(getView(), err.getMessage(), Snackbar.LENGTH_LONG).show();
                        return;
                    }
                    if (getActivity() instanceof MainActivity act) act.refreshAll();
                    else refreshData();
                }))
                .show();
    }

    private void openScannerDialog(String prefilledSku) {
        ScannerLookupDialog.show(
                requireContext(),
                repo,
                prefilledSku,
                this::tryLaunchCameraScan,
                msg -> {
                    if (getActivity() instanceof MainActivity act) act.refreshAll();
                    else refreshData();
                    if (getView() != null) Snackbar.make(getView(), msg, Snackbar.LENGTH_SHORT).show();
                },
                err -> {
                    if (getView() != null) Snackbar.make(getView(), "Error: " + err, Snackbar.LENGTH_LONG).show();
                }
        );
    }

    private void tryLaunchCameraScan() {
        boolean hasCamera = requireContext().getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
        if (!hasCamera) {
            if (getView() != null) {
                Snackbar.make(getView(), "No camera detected — using manual SKU scanner", Snackbar.LENGTH_SHORT).show();
            }
            openScannerDialog(null);
            return;
        }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchZxingCamera();
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchZxingCamera() {
        ScanOptions options = new ScanOptions();
        options.setPrompt("Scan product barcode or QR SKU");
        options.setBeepEnabled(true);
        options.setOrientationLocked(false);
        barcodeLauncher.launch(options);
    }
}
