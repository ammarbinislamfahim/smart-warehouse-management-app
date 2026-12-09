package com.example.warehouse.ui.orders;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.ui.MainActivity;
import com.example.warehouse.ui.RefreshableFragment;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

/**
 * Inbound Purchase Orders and Outbound Dispatch Orders workspace.
 */
public class OrdersFragment extends Fragment implements RefreshableFragment {
    private WarehouseRepository repo;
    private OrderAdapter adapter;
    private String filter = "ALL";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_orders, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        repo = new WarehouseRepository(requireContext());
        ChipGroup cg = view.findViewById(R.id.cg_orders_filter);
        RecyclerView rv = view.findViewById(R.id.rv_orders);
        FloatingActionButton fab = view.findViewById(R.id.fab_add_order);

        adapter = new OrderAdapter(new OrderAdapter.Listener() {
            @Override public void onFulfill(Order order) { handleFulfill(order); }
            @Override public void onCancel(Order order) { handleCancel(order); }
        });
        rv.setLayoutManager(new LinearLayoutManager(requireContext()));
        rv.setAdapter(adapter);

        cg.setOnCheckedStateChangeListener((group, checkedIds) -> {
            int id = checkedIds.isEmpty() ? R.id.chip_ord_all : checkedIds.get(0);
            if (id == R.id.chip_ord_pending) filter = "PENDING";
            else if (id == R.id.chip_ord_purchase) filter = "PURCHASE";
            else if (id == R.id.chip_ord_dispatch) filter = "DISPATCH";
            else filter = "ALL";
            refreshData();
        });

        fab.setOnClickListener(v -> CreateOrderDialog.show(requireContext(), repo, () -> {
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            else refreshData();
            if (getView() != null) Snackbar.make(getView(), "Order created", Snackbar.LENGTH_SHORT).show();
        }, err -> {
            if (getView() != null) Snackbar.make(getView(), "Error: " + err, Snackbar.LENGTH_LONG).show();
        }));

        refreshData();
    }

    private void handleFulfill(Order order) {
        var expiredSkus = repo.expiredSkusInOrder(order);
        if (!expiredSkus.isEmpty()) {
            new AlertDialog.Builder(requireContext())
                    .setTitle("Expired SKU Warning")
                    .setMessage("This dispatch includes expired batch(es):\n• "
                            + String.join("\n• ", expiredSkus)
                            + "\n\nProceed with fulfillment anyway?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Fulfill Anyway", (d, w) -> executeFulfill(order))
                    .show();
        } else {
            executeFulfill(order);
        }
    }

    private void executeFulfill(Order order) {
        repo.fulfillOrderAsync(order.id(), repo.operatorName(), (res, err) -> {
            if (!isAdded()) return;
            if (err != null) {
                if (getView() != null) Snackbar.make(getView(), err.getMessage(), Snackbar.LENGTH_LONG).show();
                return;
            }
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            else refreshData();
            if (getView() != null) Snackbar.make(getView(), "Fulfilled " + order.id(), Snackbar.LENGTH_SHORT).show();
        });
    }

    private void handleCancel(Order order) {
        repo.cancelOrderAsync(order.id(), (res, err) -> {
            if (!isAdded()) return;
            if (err != null) {
                if (getView() != null) Snackbar.make(getView(), err.getMessage(), Snackbar.LENGTH_LONG).show();
                return;
            }
            if (getActivity() instanceof MainActivity act) act.refreshAll();
            else refreshData();
            if (getView() != null) Snackbar.make(getView(), "Cancelled " + order.id(), Snackbar.LENGTH_SHORT).show();
        });
    }

    @Override
    public void refreshData() {
        if (repo == null || adapter == null) return;
        var all = repo.getAllOrders();
        var filtered = new ArrayList<Order>();
        for (var o : all) {
            if ("PENDING".equals(filter) && o.status() != OrderStatus.PENDING) continue;
            if ("PURCHASE".equals(filter) && o.type() != OrderType.PURCHASE) continue;
            if ("DISPATCH".equals(filter) && o.type() != OrderType.DISPATCH) continue;
            filtered.add(o);
        }
        adapter.submitList(filtered);
    }
}
