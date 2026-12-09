package com.example.warehouse.ui.inventory;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AutoCompleteTextView;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement.MovementType;
import com.google.android.material.button.MaterialButton;

/**
 * Barcode / SKU quick scanner and stock adjustment dialog supporting both manual entry and camera scans.
 */
public final class ScannerLookupDialog {
    private ScannerLookupDialog() {
    }

    public static void show(
            Context ctx,
            WarehouseRepository repo,
            String prefilledSku,
            Runnable onLaunchCameraScan,
            java.util.function.Consumer<String> onSuccess,
            java.util.function.Consumer<String> onError
    ) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_scanner, null);
        MaterialButton cameraBtn = view.findViewById(R.id.btn_scanner_camera);
        AutoCompleteTextView skuInput = view.findViewById(R.id.act_scan_sku);
        TextView preview = view.findViewById(R.id.tv_scan_preview);
        Spinner typeSp = view.findViewById(R.id.sp_scan_type);
        EditText qtyEt = view.findViewById(R.id.et_scan_qty);
        EditText refEt = view.findViewById(R.id.et_scan_ref);

        List<Product> products = repo.getAllProducts();
        List<String> skus = new ArrayList<>();
        for (var p : products) skus.add(p.id());
        skuInput.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_dropdown_item_1line, skus));

        MovementType[] types = new MovementType[]{
                MovementType.RECEIPT,
                MovementType.DISPATCH,
                MovementType.ADJUSTMENT,
                MovementType.RETURN,
                MovementType.EXPIRED_WRITEOFF
        };
        typeSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, types));

        Runnable updatePreview = () -> {
            String code = skuInput.getText().toString().trim();
            var found = repo.findProduct(code);
            preview.setText(found.map(p -> p.name() + " · Stock: " + p.quantity() + " " + p.unit() + " · " + p.binLocation())
                    .orElse(code.isEmpty() ? "Enter or scan a SKU code" : "Unknown SKU: " + code));
        };

        skuInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updatePreview.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        if (prefilledSku != null && !prefilledSku.isEmpty()) {
            skuInput.setText(prefilledSku);
        } else if (!skus.isEmpty()) {
            skuInput.setText(skus.get(0));
        }
        updatePreview.run();

        AlertDialog dialog = new AlertDialog.Builder(ctx)
                .setTitle("Barcode & SKU Scanner")
                .setView(view)
                .setNegativeButton("Close", null)
                .setPositiveButton("Apply Movement", (d, w) -> {
                    try {
                        String sku = skuInput.getText().toString().trim();
                        MovementType type = (MovementType) typeSp.getSelectedItem();
                        int qty = Integer.parseInt(qtyEt.getText().toString().trim());
                        String ref = refEt.getText().toString().trim();
                        repo.recordMovementAsync(sku, type, qty, ref, "Mobile scanner lookup", repo.operatorName(),
                                (saved, err) -> {
                                    if (err != null) {
                                        onError.accept(err.getMessage());
                                    } else {
                                        onSuccess.accept(saved.productId() + " " + saved.formattedDelta() + " -> " + saved.quantityAfter());
                                    }
                                });
                    } catch (Exception ex) {
                        onError.accept(ex.getMessage());
                    }
                })
                .create();

        cameraBtn.setOnClickListener(v -> {
            dialog.dismiss();
            onLaunchCameraScan.run();
        });

        dialog.show();
    }
}
