package com.example.warehouse.ui.ledger;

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
import com.example.warehouse.model.StockMovement;

/**
 * RecyclerView adapter for tamper-evident SHA-256 stock movement entries.
 */
public class MovementAdapter extends RecyclerView.Adapter<MovementAdapter.VH> {
    private final List<StockMovement> items = new ArrayList<>();

    public void submitList(List<StockMovement> movements) {
        items.clear();
        if (movements != null) items.addAll(movements);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_movement, parent, false);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(@NonNull VH h, int position) {
        StockMovement m = items.get(position);
        h.title.setText(String.format(Locale.US, "#%d · %s (%s) · %s",
                m.id(), m.productId(), m.productName(), m.type().label()));
        h.delta.setText(String.format(Locale.US, "%s (%d -> %d)",
                m.formattedDelta(), m.quantityBefore(), m.quantityAfter()));
        var ctx = h.itemView.getContext();
        h.delta.setTextColor(ctx.getColor(m.quantityDelta() >= 0 ? R.color.wm_success : R.color.wm_danger));
        h.sub.setText(String.format(Locale.US, "Ref: %s · By: %s · %s",
                m.referenceNo().isEmpty() ? "-" : m.referenceNo(),
                m.createdBy(), m.reason()));
        h.hash.setText("SHA-256: " + m.shortHash() + "…  prev: "
                + (m.prevHash() != null && m.prevHash().length() >= 8 ? m.prevHash().substring(0, 8) : "-"));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final TextView title;
        final TextView delta;
        final TextView sub;
        final TextView hash;

        VH(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.tv_mv_title);
            delta = itemView.findViewById(R.id.tv_mv_delta);
            sub = itemView.findViewById(R.id.tv_mv_sub);
            hash = itemView.findViewById(R.id.tv_mv_hash);
        }
    }
}
