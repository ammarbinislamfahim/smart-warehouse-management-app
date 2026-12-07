package com.example.warehouse.ui.overview;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.example.warehouse.model.Product;
import com.example.warehouse.model.WarehouseLocation;

/**
 * Custom Canvas chart rendering Stock Health breakdown and Warehouse Capacity utilization.
 */
public class StockChartsView extends View {
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgBarPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mutedPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private int inStockCount;
    private int lowStockCount;
    private int expiredCount;
    private int outOfStockCount;
    private List<WarehouseLocation> warehouses = new ArrayList<>();
    private Map<String, Integer> warehouseUnits = java.util.Collections.emptyMap();

    public StockChartsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float density = context.getResources().getDisplayMetrics().density;
        textPaint.setTextSize(12f * density);
        textPaint.setColor(0xFF1E293B);
        mutedPaint.setTextSize(11f * density);
        mutedPaint.setColor(0xFF64748B);
        bgBarPaint.setColor(0xFFE2E8F0);
    }

    public void setData(List<Product> products, List<WarehouseLocation> warehouses, Map<String, Integer> units) {
        inStockCount = 0;
        lowStockCount = 0;
        expiredCount = 0;
        outOfStockCount = 0;
        for (var p : products) {
            if (p.isExpired()) {
                expiredCount++;
            } else if (p.isOutOfStock()) {
                outOfStockCount++;
            } else if (p.isLowStock()) {
                lowStockCount++;
            } else {
                inStockCount++;
            }
        }
        this.warehouses = warehouses == null ? new ArrayList<>() : warehouses;
        this.warehouseUnits = units == null ? java.util.Collections.emptyMap() : units;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float d = getResources().getDisplayMetrics().density;
        int rows = 4 + Math.max(1, warehouses.size());
        int desiredHeight = Math.round((70 + rows * 34) * d);
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), desiredHeight);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float pad = 12f * d;
        float w = getWidth() - pad * 2;
        if (w <= 0) return;

        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        textPaint.setColor(night ? 0xFFF1F5F9 : 0xFF1E293B);
        mutedPaint.setColor(night ? 0xFF94A3B8 : 0xFF64748B);
        bgBarPaint.setColor(night ? 0xFF334155 : 0xFFE2E8F0);

        float y = 20f * d;
        textPaint.setFakeBoldText(true);
        canvas.drawText("Inventory Health Breakdown", pad, y, textPaint);
        textPaint.setFakeBoldText(false);
        y += 14f * d;

        int total = Math.max(1, inStockCount + lowStockCount + expiredCount + outOfStockCount);
        y = drawRow(canvas, pad, y, w, d, "Healthy", inStockCount, total, 0xFF059669);
        y = drawRow(canvas, pad, y, w, d, "Low Stock", lowStockCount, total, 0xFFD97706);
        y = drawRow(canvas, pad, y, w, d, "Expired", expiredCount, total, 0xFFDC2626);
        y = drawRow(canvas, pad, y, w, d, "Out of Stock", outOfStockCount, total, 0xFF64748B);

        y += 12f * d;
        textPaint.setFakeBoldText(true);
        canvas.drawText("Warehouse Capacity Utilization", pad, y, textPaint);
        textPaint.setFakeBoldText(false);
        y += 14f * d;

        for (var wh : warehouses) {
            int used = warehouseUnits.containsKey(wh.id()) ? warehouseUnits.get(wh.id()) : 0;
            int cap = Math.max(1, wh.capacity());
            int color = used > cap * 0.85 ? 0xFFD97706 : 0xFF2563EB;
            y = drawRow(canvas, pad, y, w, d, wh.id(), used, cap, color);
        }
    }

    private float drawRow(Canvas canvas, float pad, float y, float w, float d,
                          String label, int val, int max, int color) {
        float labelW = 92f * d;
        float countW = 68f * d;
        float barW = Math.max(40f * d, w - labelW - countW);
        float barH = 12f * d;

        canvas.drawText(label, pad, y + 10f * d, textPaint);
        rect.set(pad + labelW, y, pad + labelW + barW, y + barH);
        canvas.drawRoundRect(rect, 6f * d, 6f * d, bgBarPaint);

        float ratio = Math.min(1f, Math.max(0f, val / (float) Math.max(1, max)));
        if (ratio > 0f) {
            barPaint.setColor(color);
            rect.set(pad + labelW, y, pad + labelW + barW * ratio, y + barH);
            canvas.drawRoundRect(rect, 6f * d, 6f * d, barPaint);
        }

        String stat = String.format(Locale.US, "%d/%d", val, max);
        canvas.drawText(stat, pad + labelW + barW + 8f * d, y + 10f * d, mutedPaint);
        return y + 26f * d;
    }
}
