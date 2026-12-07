package com.example.warehouse.ui.orders;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.google.android.material.button.MaterialButton;

/**
 * RecyclerView adapter displaying inbound purchase and outbound dispatch orders.
 */
public class OrderAdapter extends RecyclerView.Adapter<OrderAdapter.VH> {
    public interface Listener {
        void onFulfill(Order order);
        void onCancel(Order order);
    }

    private final List<Order> items = new ArrayList<>();
    private final Listener listener;

    public OrderAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<Order> orders) {
        items.clear();
        if (orders != null) items.addAll(orders);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_order, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Order o = items.get(position);
        h.title.setText(o.id() + " · " + o.type().label());
        h.meta.setText(String.format(Locale.US, "%s · Hub %s · %d units · Tk %s · Due %s",
                o.partnerName(), o.warehouseId() == null ? "-" : o.warehouseId(),
                o.totalUnits(), o.totalAmount().toPlainString(), o.expectedDate()));

        var lines = new StringBuilder();
        for (var li : o.items()) {
            lines.append(String.format(Locale.US, "• %s (%s) × %d @ Tk %s\n",
                    li.productId(), li.productName(), li.quantity(), li.unitPrice().toPlainString()));
        }
        h.lines.setText(lines.toString().trim());

        var ctx = h.itemView.getContext();
        h.status.setText(o.status().label().toUpperCase(Locale.US));
        if (o.status() == OrderStatus.COMPLETED) {
            h.status.setBackgroundColor(ctx.getColor(R.color.wm_success_bg));
            h.status.setTextColor(ctx.getColor(R.color.wm_success));
            h.actions.setVisibility(View.GONE);
        } else if (o.status() == OrderStatus.CANCELLED) {
            h.status.setBackgroundColor(ctx.getColor(R.color.wm_danger_bg));
            h.status.setTextColor(ctx.getColor(R.color.wm_danger));
            h.actions.setVisibility(View.GONE);
        } else {
            h.status.setBackgroundColor(ctx.getColor(R.color.wm_warn_bg));
            h.status.setTextColor(ctx.getColor(R.color.wm_warn));
            h.actions.setVisibility(View.VISIBLE);
        }

        h.fulfillBtn.setOnClickListener(v -> listener.onFulfill(o));
        h.cancelBtn.setOnClickListener(v -> listener.onCancel(o));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView status;
        final TextView meta;
        final TextView lines;
        final View actions;
        final MaterialButton fulfillBtn;
        final MaterialButton cancelBtn;

        VH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.tv_ord_title);
            status = itemView.findViewById(R.id.tv_ord_status);
            meta = itemView.findViewById(R.id.tv_ord_meta);
            lines = itemView.findViewById(R.id.tv_ord_lines);
            actions = itemView.findViewById(R.id.ll_ord_actions);
            fulfillBtn = itemView.findViewById(R.id.btn_ord_fulfill);
            cancelBtn = itemView.findViewById(R.id.btn_ord_cancel);
        }
    }
}
