package com.example.warehouse.ui.orders;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.OrderItem;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.WarehouseLocation;
import com.google.android.material.button.MaterialButton;

/**
 * Multi-line dialog for creating inbound purchase orders or outbound dispatch orders.
 */
public final class CreateOrderDialog {
    private CreateOrderDialog() {
    }

    public static void show(Context ctx, WarehouseRepository repo, Runnable onSaved, java.util.function.Consumer<String> onError) {
        View view = LayoutInflater.from(ctx).inflate(R.layout.dialog_order, null);
        EditText idEt = view.findViewById(R.id.et_o_id);
        Spinner typeSp = view.findViewById(R.id.sp_o_type);
        EditText partnerEt = view.findViewById(R.id.et_o_partner);
        Spinner whSp = view.findViewById(R.id.sp_o_wh);
        EditText notesEt = view.findViewById(R.id.et_o_notes);
        Spinner skuSp = view.findViewById(R.id.sp_o_sku);
        EditText qtyEt = view.findViewById(R.id.et_o_qty);
        MaterialButton addLineBtn = view.findViewById(R.id.btn_o_add_line);
        TextView linesTv = view.findViewById(R.id.tv_o_lines);

        idEt.setText("ORD-" + (System.currentTimeMillis() % 10000));
        typeSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, OrderType.values()));

        List<WarehouseLocation> warehouses = repo.getAllWarehouses();
        List<String> whLabels = new ArrayList<>();
        for (var w : warehouses) whLabels.add(w.id() + " - " + w.name());
        whSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, whLabels));

        List<Product> products = repo.getAllProducts();
        List<String> skuLabels = new ArrayList<>();
        for (var p : products) skuLabels.add(p.id() + " · " + p.name() + " (Stock: " + p.quantity() + ")");
        skuSp.setAdapter(new ArrayAdapter<>(ctx, android.R.layout.simple_spinner_dropdown_item, skuLabels));

        List<OrderItem> draftItems = new ArrayList<>();
        final String[] firstSupplierId = {null};
        addLineBtn.setOnClickListener(v -> {
            if (products.isEmpty()) return;
            try {
                Product p = products.get(skuSp.getSelectedItemPosition());
                int qty = Integer.parseInt(qtyEt.getText().toString().trim());
                if (qty <= 0) throw new IllegalArgumentException("Quantity must be positive");
                OrderType t = (OrderType) typeSp.getSelectedItem();
                if (firstSupplierId[0] == null && p.supplierId() != null) {
                    firstSupplierId[0] = p.supplierId();
                }
                BigDecimal unitPrice = (t == OrderType.PURCHASE && p.costPrice().compareTo(BigDecimal.ZERO) > 0)
                        ? p.costPrice()
                        : p.price();
                boolean merged = false;
                for (int i = 0; i < draftItems.size(); i++) {
                    if (draftItems.get(i).productId().equals(p.id())) {
                        OrderItem prev = draftItems.get(i);
                        draftItems.set(i, new OrderItem(p.id(), p.name(), prev.quantity() + qty, unitPrice));
                        merged = true;
                        break;
                    }
                }
                if (!merged) {
                    draftItems.add(new OrderItem(p.id(), p.name(), qty, unitPrice));
                }
                var sb = new StringBuilder();
                for (var item : draftItems) {
                    sb.append(String.format(Locale.US, "• %s × %d @ Tk %s\n",
                            item.productId(), item.quantity(), item.unitPrice().toPlainString()));
                }
                linesTv.setText(sb.toString().trim());
            } catch (Exception ex) {
                onError.accept(ex.getMessage());
            }
        });

        new AlertDialog.Builder(ctx)
                .setTitle("Create Warehouse Order")
                .setView(view)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create Order", (d, w) -> {
                    try {
                        String orderId = idEt.getText().toString().trim();
                        if (repo.orderExists(orderId)) {
                            throw new IllegalArgumentException("Order ID '" + orderId + "' already exists");
                        }
                        OrderType type = (OrderType) typeSp.getSelectedItem();
                        String whId = warehouses.isEmpty() ? null : warehouses.get(whSp.getSelectedItemPosition()).id();
                        LocalDate today = LocalDate.now();
                        Order order = new Order(
                                orderId,
                                type,
                                partnerEt.getText().toString().trim(),
                                type == OrderType.PURCHASE ? firstSupplierId[0] : null,
                                whId,
                                OrderStatus.PENDING,
                                today,
                                today.plusDays(3),
                                notesEt.getText().toString().trim(),
                                draftItems
                        );
                        repo.saveOrder(order);
                        onSaved.run();
                    } catch (Exception ex) {
                        onError.accept(ex.getMessage());
                    }
                })
                .show();
    }
}
