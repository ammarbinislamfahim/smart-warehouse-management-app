package com.example.warehouse.ui.partners;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Supplier;

/**
 * Dialog for creating or editing a Supplier record.
 */
public final class SupplierDialog {
    private SupplierDialog() {
    }

    public static void show(Context ctx, WarehouseRepository repo, Supplier existing, Runnable onSaved, java.util.function.Consumer<String> onError) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_supplier, null);
        EditText idEt = view.findViewById(R.id.et_s_id);
        EditText nameEt = view.findViewById(R.id.et_s_name);
        EditText contactEt = view.findViewById(R.id.et_s_contact);
        EditText emailEt = view.findViewById(R.id.et_s_email);
        EditText phoneEt = view.findViewById(R.id.et_s_phone);
        EditText addrEt = view.findViewById(R.id.et_s_addr);
        EditText leadEt = view.findViewById(R.id.et_s_lead);
        EditText notesEt = view.findViewById(R.id.et_s_notes);

        if (existing != null) {
            idEt.setText(existing.id());
            idEt.setEnabled(false);
            nameEt.setText(existing.name());
            contactEt.setText(existing.contactName());
            emailEt.setText(existing.email());
            phoneEt.setText(existing.phone());
            addrEt.setText(existing.address());
            leadEt.setText(String.valueOf(existing.leadTimeDays()));
            notesEt.setText(existing.notes());
        }

        new AlertDialog.Builder(ctx)
                .setTitle(existing == null ? "Add Supplier" : "Edit " + existing.id())
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    try {
                        Supplier s = new Supplier(
                                idEt.getText().toString(),
                                nameEt.getText().toString(),
                                contactEt.getText().toString(),
                                emailEt.getText().toString(),
                                phoneEt.getText().toString(),
                                addrEt.getText().toString(),
                                Integer.parseInt(leadEt.getText().toString().trim()),
                                notesEt.getText().toString()
                        );
                        repo.saveSupplierAsync(s, existing == null, (res, err) -> {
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
