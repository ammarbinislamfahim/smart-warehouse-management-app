package com.example.warehouse.ui.inventory;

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
import com.example.warehouse.model.Product;
import com.google.android.material.button.MaterialButton;

/**
 * RecyclerView adapter displaying inventory SKUs with status badges and quick actions.
 */
public class ProductAdapter extends RecyclerView.Adapter<ProductAdapter.VH> {
    public interface Listener {
        void onMoveStock(Product product);
        void onEdit(Product product);
        void onDelete(Product product);
    }

    private final List<Product> items = new ArrayList<>();
    private final Listener listener;

    public ProductAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submitList(List<Product> products) {
        items.clear();
        if (products != null) items.addAll(products);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_product, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        Product p = items.get(position);
        h.title.setText(p.id() + " · " + p.name());
        h.sub.setText(String.format(Locale.US, "%s · %s · Bin %s",
                p.category(), p.warehouseId() == null ? "No Hub" : p.warehouseId(), p.binLocation()));
        h.metrics.setText(String.format(Locale.US, "Qty: %d %s (Reorder <= %d) · Tk %s · %s",
                p.quantity(), p.unit(), p.reorderLevel(), p.price().toPlainString(), p.status()));

        var ctx = h.itemView.getContext();
        if (p.isExpired() || p.isOutOfStock()) {
            h.badge.setText(p.isExpired() ? "EXPIRED" : "OUT");
            h.badge.setBackgroundColor(ctx.getColor(R.color.wm_danger_bg));
            h.badge.setTextColor(ctx.getColor(R.color.wm_danger));
        } else if (p.isLowStock() || p.isExpiringSoon()) {
            h.badge.setText(p.isLowStock() ? "LOW STOCK" : "EXPIRING");
            h.badge.setBackgroundColor(ctx.getColor(R.color.wm_warn_bg));
            h.badge.setTextColor(ctx.getColor(R.color.wm_warn));
        } else {
            h.badge.setText("HEALTHY");
            h.badge.setBackgroundColor(ctx.getColor(R.color.wm_success_bg));
            h.badge.setTextColor(ctx.getColor(R.color.wm_success));
        }

        h.moveBtn.setOnClickListener(v -> listener.onMoveStock(p));
        h.editBtn.setOnClickListener(v -> listener.onEdit(p));
        h.delBtn.setOnClickListener(v -> listener.onDelete(p));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView badge;
        final TextView sub;
        final TextView metrics;
        final MaterialButton moveBtn;
        final MaterialButton editBtn;
        final MaterialButton delBtn;

        VH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.tv_prod_title);
            badge = itemView.findViewById(R.id.tv_prod_badge);
            sub = itemView.findViewById(R.id.tv_prod_sub);
            metrics = itemView.findViewById(R.id.tv_prod_metrics);
            moveBtn = itemView.findViewById(R.id.btn_prod_move);
            editBtn = itemView.findViewById(R.id.btn_prod_edit);
            delBtn = itemView.findViewById(R.id.btn_prod_delete);
        }
    }
}
