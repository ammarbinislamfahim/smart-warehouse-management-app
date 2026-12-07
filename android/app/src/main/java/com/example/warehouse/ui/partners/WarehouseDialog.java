package com.example.warehouse.ui.partners;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.WarehouseLocation;
import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Dialog for creating or editing a WarehouseLocation hub.
 */
public final class WarehouseDialog {
    private WarehouseDialog() {
    }

    public static void show(Context ctx, WarehouseRepository repo, WarehouseLocation existing, Runnable onSaved, java.util.function.Consumer<String> onError) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_warehouse, null);
        EditText idEt = view.findViewById(R.id.et_w_id);
        EditText nameEt = view.findViewById(R.id.et_w_name);
        EditText addrEt = view.findViewById(R.id.et_w_addr);
        EditText mgrEt = view.findViewById(R.id.et_w_mgr);
        EditText capEt = view.findViewById(R.id.et_w_cap);
        MaterialSwitch activeSw = view.findViewById(R.id.sw_w_active);

        if (existing != null) {
            idEt.setText(existing.id());
            idEt.setEnabled(false);
            nameEt.setText(existing.name());
            addrEt.setText(existing.address());
            mgrEt.setText(existing.managerName());
            capEt.setText(String.valueOf(existing.capacity()));
            activeSw.setChecked(existing.active());
        }

        new AlertDialog.Builder(ctx)
                .setTitle(existing == null ? "Add Warehouse Hub" : "Edit " + existing.id())
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        WarehouseLocation wh = new WarehouseLocation(
                                idEt.getText().toString(),
                                nameEt.getText().toString(),
                                addrEt.getText().toString(),
                                mgrEt.getText().toString(),
                                Integer.parseInt(capEt.getText().toString().trim()),
                                activeSw.isChecked()
                        );
                        repo.saveWarehouseAsync(wh, existing == null, (res, err) -> {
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
