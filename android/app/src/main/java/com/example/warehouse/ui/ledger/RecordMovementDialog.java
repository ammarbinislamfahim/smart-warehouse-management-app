package com.example.warehouse.ui.ledger;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement.MovementType;

/**
 * Dialog for recording an atomic, hash-chained stock ledger movement.
 */
public final class RecordMovementDialog {
    private RecordMovementDialog() {
    }

    public static void show(Context ctx, WarehouseRepository repo, Runnable onSaved, java.util.function.Consumer<String> onError) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_movement, null);
        Spinner skuSp = view.findViewById(R.id.sp_m_sku);
        Spinner typeSp = view.findViewById(R.id.sp_m_type);
        EditText qtyEt = view.findViewById(R.id.et_m_qty);
        EditText refEt = view.findViewById(R.id.et_m_ref);
        EditText reasonEt = view.findViewById(R.id.et_m_reason);

        List<Product> products = repo.getAllProducts();
        List<String> labels = new ArrayList<>();
        for (var p : products) labels.add(p.id() + " · " + p.name() + " (" + p.quantity() + ")");
        skuSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, labels));

        MovementType[] types = new MovementType[]{
                MovementType.RECEIPT,
                MovementType.DISPATCH,
                MovementType.ADJUSTMENT,
                MovementType.RETURN,
                MovementType.EXPIRED_WRITEOFF
        };
        typeSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, types));

        new AlertDialog.Builder(ctx)
                .setTitle("Record Stock Movement")
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Record", (d, w) -> {
                    if (products.isEmpty()) return;
                    try {
                        Product p = products.get(skuSp.getSelectedItemPosition());
                        MovementType type = (MovementType) typeSp.getSelectedItem();
                        int qty = Integer.parseInt(qtyEt.getText().toString().trim());
                        repo.recordMovementAsync(
                                p.id(), type, qty,
                                refEt.getText().toString().trim(),
                                reasonEt.getText().toString().trim(),
                                repo.operatorName(),
                                (saved, err) -> {
                                    if (err != null) onError.accept(err.getMessage());
                                    else onSaved.run();
                                }
                        );
                    } catch (Exception ex) {
                        onError.accept(ex.getMessage());
                    }
                })
                .show();
    }
}
