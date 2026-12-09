package com.example.warehouse.ui.copilot;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.WarehouseSimulation;
import com.example.warehouse.model.WarehouseSimulation.CopilotResponse;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.MainActivity.NavSection;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.snackbar.Snackbar;

/**
 * Natural-language Copilot command bottom sheet supporting search, navigation, stock moves, and optimization.
 */
public final class CopilotBottomSheet {
    private CopilotBottomSheet() {
    }

    public static void show(MainActivity activity, WarehouseRepository repo) {
        Context ctx = activity;
        BottomSheetDialog dialog = new BottomSheetDialog(ctx);
        View view = LayoutInflater.from(ctx).inflate(R.layout.bottom_sheet_copilot, null);
        EditText queryEt = view.findViewById(R.id.et_copilot_query);
        MaterialButton runBtn = view.findViewById(R.id.btn_copilot_run);
        TextView resultTv = view.findViewById(R.id.tv_copilot_result);
        MaterialButton applyBtn = view.findViewById(R.id.btn_copilot_apply);

        final CopilotResponse[] lastResp = new CopilotResponse[1];

        runBtn.setOnClickListener(v -> {
            CopilotResponse res = WarehouseSimulation.parseCopilotCommand(
                    queryEt.getText().toString(),
                    repo.getAllProducts(),
                    repo.getAllWarehouses(),
                    repo.getAllOrders()
            );
            lastResp[0] = res;
            var sb = new StringBuilder(res.headline()).append("\n").append(res.detail());
            if (!res.matchedProducts().isEmpty()) {
                sb.append("\n\nMatched SKUs:");
                for (var p : res.matchedProducts()) {
                    sb.append(String.format(Locale.US, "\n• %s (%s) · %d %s · %s",
                            p.id(), p.name(), p.quantity(), p.unit(), p.status()));
                }
            }
            resultTv.setText(sb.toString());
            applyBtn.setVisibility(res.intent() == WarehouseSimulation.CopilotIntent.HELP ? View.GONE : View.VISIBLE);
        });

        applyBtn.setOnClickListener(v -> {
            CopilotResponse res = lastResp[0];
            if (res == null) return;
            dialog.dismiss();
            executeCopilot(activity, repo, res);
        });

        dialog.setContentView(view);
        dialog.show();
    }

    private static void executeCopilot(MainActivity act, WarehouseRepository repo, CopilotResponse res) {
        switch (res.intent()) {
            case NAVIGATE -> {
                if (res.targetSection() != null) {
                    act.navigateToSection(NavSection.valueOf(res.targetSection()), null);
                }
            }
            case QUERY_PRODUCTS -> act.navigateToSection(NavSection.INVENTORY, res.productId());
            case STOCK_MOVE -> {
                if (res.productId() != null && res.movementType() != null && res.quantity() != null) {
                    repo.recordMovementAsync(
                            res.productId(), res.movementType(), res.quantity(),
                            "COPILOT", "Executed via NL Copilot", repo.operatorName(),
                            (saved, err) -> {
                                if (act.isFinishing() || act.isDestroyed()) return;
                                if (err != null) {
                                    Snackbar.make(act.findViewById(R.id.fragment_container),
                                            err.getMessage(), Snackbar.LENGTH_LONG).show();
                                    return;
                                }
                                act.navigateToSection(NavSection.INVENTORY, res.productId());
                                Snackbar.make(act.findViewById(R.id.fragment_container),
                                        "Copilot applied " + saved.formattedDelta() + " to " + res.productId(),
                                        Snackbar.LENGTH_SHORT).show();
                            });
                }
            }
            case DP_RESTOCK -> {
                act.setPendingSmartOpsAction(null, res.budget() != null ? res.budget().toPlainString() : "35000");
                act.navigateToSection(NavSection.INTELLIGENCE, null);
            }
            case PICK_ROUTE -> {
                act.setPendingSmartOpsAction(res.orderId(), null);
                act.navigateToSection(NavSection.INTELLIGENCE, null);
            }
            case VERIFY_INTEGRITY -> act.navigateToSection(NavSection.LEDGER, null);
            case OPEN_SCANNER -> act.navigateToSection(NavSection.INVENTORY, null);
            case HELP -> {
            }
        }
    }
}
