package com.example.warehouse.ui.inventory;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;

import androidx.appcompat.app.AlertDialog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;

/**
 * Dialog for adding or editing a Product SKU in local SQLite.
 */
public final class ProductFormDialog {
    private ProductFormDialog() {
    }

    public static void show(Context ctx, WarehouseRepository repo, Product existing, Runnable onSaved, java.util.function.Consumer<String> onError) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_product, null);
        EditText idEt = view.findViewById(R.id.et_p_id);
        EditText nameEt = view.findViewById(R.id.et_p_name);
        EditText catEt = view.findViewById(R.id.et_p_cat);
        Spinner supSp = view.findViewById(R.id.sp_p_sup);
        Spinner whSp = view.findViewById(R.id.sp_p_wh);
        EditText binEt = view.findViewById(R.id.et_p_bin);
        EditText makeEt = view.findViewById(R.id.et_p_make);
        EditText expEt = view.findViewById(R.id.et_p_exp);
        EditText costEt = view.findViewById(R.id.et_p_cost);
        EditText priceEt = view.findViewById(R.id.et_p_price);
        EditText qtyEt = view.findViewById(R.id.et_p_qty);
        EditText reorderEt = view.findViewById(R.id.et_p_reorder);
        EditText unitEt = view.findViewById(R.id.et_p_unit);

        List<Supplier> suppliers = repo.getAllSuppliers();
        List<String> supLabels = new ArrayList<>();
        supLabels.add("(None)");
        for (var s : suppliers) supLabels.add(s.id() + " - " + s.name());
        supSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, supLabels));

        List<WarehouseLocation> warehouses = repo.getAllWarehouses();
        List<String> whLabels = new ArrayList<>();
        whLabels.add("(None)");
        for (var w : warehouses) whLabels.add(w.id() + " - " + w.name());
        whSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, whLabels));

        if (existing != null) {
            idEt.setText(existing.id());
            idEt.setEnabled(false);
            nameEt.setText(existing.name());
            catEt.setText(existing.category());
            binEt.setText(existing.binLocation());
            makeEt.setText(existing.makingDate().toString());
            expEt.setText(existing.expiryDate().toString());
            costEt.setText(existing.costPrice().toPlainString());
            priceEt.setText(existing.price().toPlainString());
            qtyEt.setText(String.valueOf(existing.quantity()));
            reorderEt.setText(String.valueOf(existing.reorderLevel()));
            unitEt.setText(existing.unit());
            if (existing.supplierId() != null) {
                for (int i = 0; i < suppliers.size(); i++) {
                    if (suppliers.get(i).id().equals(existing.supplierId())) supSp.setSelection(i + 1);
                }
            }
            if (existing.warehouseId() != null) {
                for (int i = 0; i < warehouses.size(); i++) {
                    if (warehouses.get(i).id().equals(existing.warehouseId())) whSp.setSelection(i + 1);
                }
            }
        } else {
            makeEt.setText(LocalDate.now().toString());
            expEt.setText(LocalDate.now().plusDays(180).toString());
            binEt.setText("A-01-01");
            reorderEt.setText("15");
            unitEt.setText("pcs");
            costEt.setText("0.00");
        }

        new AlertDialog.Builder(ctx)
                .setTitle(existing == null ? "Add Product SKU" : "Edit " + existing.id())
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        int sIdx = supSp.getSelectedItemPosition();
                        String supId = sIdx > 0 ? suppliers.get(sIdx - 1).id() : null;
                        int wIdx = whSp.getSelectedItemPosition();
                        String whId = wIdx > 0 ? warehouses.get(wIdx - 1).id() : null;

                        Product p = new Product(
                                idEt.getText().toString(),
                                nameEt.getText().toString(),
                                catEt.getText().toString(),
                                supId,
                                whId,
                                binEt.getText().toString(),
                                LocalDate.parse(makeEt.getText().toString().trim()),
                                LocalDate.parse(expEt.getText().toString().trim()),
                                new BigDecimal(costEt.getText().toString().trim()),
                                new BigDecimal(priceEt.getText().toString().trim()),
                                Integer.parseInt(qtyEt.getText().toString().trim()),
                                Integer.parseInt(reorderEt.getText().toString().trim()),
                                unitEt.getText().toString()
                        );
                        repo.saveProductAsync(p, existing == null, (res, err) -> {
                            if (err != null) {
                                onError.accept(err.getMessage());
                            } else {
                                onSaved.run();
                            }
                        });
                    } catch (Exception ex) {
                        onError.accept(ex.getMessage());
                    }
                })
                .show();
    }
}
