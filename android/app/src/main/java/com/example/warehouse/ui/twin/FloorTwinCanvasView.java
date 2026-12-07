package com.example.warehouse.ui.twin;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.example.warehouse.model.Product;

/**
 * Interactive touch Canvas rendering Zones A-D warehouse rack bins colored by stock/expiry health.
 */
public class FloorTwinCanvasView extends View {
    public interface OnBinSelectedListener {
        void onBinSelected(Product product);
    }

    private record BinCell(Product product, RectF bounds) {
    }

    private final Paint cardFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zoneBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint titlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint binPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final List<BinCell> cells = new ArrayList<>();
    private final Map<Character, List<Product>> byZone = new LinkedHashMap<>();
    private String selectedSku;
    private OnBinSelectedListener listener;

    public FloorTwinCanvasView(Context context, AttributeSet attrs) {
        super(context, attrs);
        cardStrokePaint.setStyle(Paint.Style.STROKE);
        float d = context.getResources().getDisplayMetrics().density;
        cardStrokePaint.setStrokeWidth(2f * d);
        titlePaint.setTextSize(13f * d);
        titlePaint.setFakeBoldText(true);
        binPaint.setTextSize(12f * d);
        binPaint.setFakeBoldText(true);
        subPaint.setTextSize(11f * d);
    }

    public void setOnBinSelectedListener(OnBinSelectedListener listener) {
        this.listener = listener;
    }

    public void setProducts(List<Product> products) {
        byZone.clear();
        if (products != null) {
            var sorted = new ArrayList<>(products);
            sorted.sort((a, b) -> a.binLocation().compareToIgnoreCase(b.binLocation()));
            for (var p : sorted) {
                String bin = p.binLocation();
                char z = bin.isEmpty() ? 'A' : Character.toUpperCase(bin.charAt(0));
                byZone.computeIfAbsent(z, k -> new ArrayList<>()).add(p);
            }
        }
        requestLayout();
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        float d = getResources().getDisplayMetrics().density;
        int cols = computeCols(width, d);
        float cellH = 78f * d;
        float gap = 8f * d;
        float y = 12f * d;
        for (var entry : byZone.entrySet()) {
            y += 30f * d;
            int rows = (int) Math.ceil(entry.getValue().size() / (double) cols);
            y += rows * (cellH + gap) + 14f * d;
        }
        int minH = Math.round(240f * d);
        setMeasuredDimension(width, Math.max(minH, Math.round(y + 12f * d)));
    }

    private static int computeCols(int widthPx, float density) {
        return Math.max(2, (int) (widthPx / (152f * density)));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        cells.clear();
        float d = getResources().getDisplayMetrics().density;
        float pad = 12f * d;
        float w = getWidth() - pad * 2;
        if (w <= 0) return;

        boolean night = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        titlePaint.setColor(night ? 0xFFF1F5F9 : 0xFF0F172A);
        zoneBgPaint.setColor(night ? 0xFF1E293B : 0xFFF1F5F9);

        int cols = computeCols(getWidth(), d);
        float gap = 8f * d;
        float cellW = (w - gap * (cols - 1) - 16f * d) / cols;
        float cellH = 78f * d;
        float textPadX = 8f * d;
        float maxTextW = Math.max(1f, cellW - textPadX * 2f);

        float y = 12f * d;
        if (byZone.isEmpty()) {
            canvas.drawText("No bins found in selected warehouse.", pad, y + 24f * d, titlePaint);
            return;
        }

        for (var entry : byZone.entrySet()) {
            char zone = entry.getKey();
            var list = entry.getValue();
            int rows = (int) Math.ceil(list.size() / (double) cols);
            float zoneH = 30f * d + rows * (cellH + gap) + 8f * d;

            RectF zoneRect = new RectF(pad, y, pad + w, y + zoneH);
            canvas.drawRoundRect(zoneRect, 12f * d, 12f * d, zoneBgPaint);
            canvas.drawText("Zone " + zone + " · " + list.size() + " bin(s)", pad + 10f * d, y + 20f * d, titlePaint);

            float startY = y + 30f * d;
            for (int i = 0; i < list.size(); i++) {
                Product p = list.get(i);
                int r = i / cols;
                int c = i % cols;
                float cx = pad + 8f * d + c * (cellW + gap);
                float cy = startY + r * (cellH + gap);
                RectF box = new RectF(cx, cy, cx + cellW, cy + cellH);

                int fill;
                int stroke;
                int textCol;
                if (p.isExpired() || p.isOutOfStock()) {
                    fill = night ? 0xFF450A0A : 0xFFFEE2E2;
                    stroke = 0xFFDC2626;
                    textCol = night ? 0xFFFECACA : 0xFF991B1B;
                } else if (p.isLowStock() || p.isExpiringSoon()) {
                    fill = night ? 0xFF451A03 : 0xFFFEF3C7;
                    stroke = 0xFFD97706;
                    textCol = night ? 0xFFFDE68A : 0xFF92400E;
                } else {
                    fill = night ? 0xFF064E3B : 0xFFD1FAE5;
                    stroke = 0xFF059669;
                    textCol = night ? 0xFFA7F3D0 : 0xFF065F46;
                }

                cardFillPaint.setColor(fill);
                cardStrokePaint.setColor(p.id().equals(selectedSku) ? 0xFF2563EB : stroke);
                cardStrokePaint.setStrokeWidth((p.id().equals(selectedSku) ? 3f : 1.5f) * d);
                canvas.drawRoundRect(box, 10f * d, 10f * d, cardFillPaint);
                canvas.drawRoundRect(box, 10f * d, 10f * d, cardStrokePaint);

                binPaint.setColor(textCol);
                subPaint.setColor(textCol);
                CharSequence binLabel = TextUtils.ellipsize(p.binLocation(), binPaint, maxTextW, TextUtils.TruncateAt.END);
                CharSequence skuLine = TextUtils.ellipsize(p.id() + " · " + p.name(), subPaint, maxTextW, TextUtils.TruncateAt.END);
                CharSequence statusLine = TextUtils.ellipsize(
                        String.format(Locale.US, "%d %s · %s", p.quantity(), p.unit(), p.status()),
                        subPaint, maxTextW, TextUtils.TruncateAt.END);

                canvas.save();
                canvas.clipRect(box);
                canvas.drawText(binLabel, 0, binLabel.length(), cx + textPadX, cy + 20f * d, binPaint);
                canvas.drawText(skuLine, 0, skuLine.length(), cx + textPadX, cy + 40f * d, subPaint);
                canvas.drawText(statusLine, 0, statusLine.length(), cx + textPadX, cy + 60f * d, subPaint);
                canvas.restore();

                cells.add(new BinCell(p, box));
            }
            y += zoneH + 12f * d;
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (event.getAction() == MotionEvent.ACTION_UP) {
            float x = event.getX();
            float y = event.getY();
            for (var cell : cells) {
                if (cell.bounds().contains(x, y)) {
                    selectedSku = cell.product().id();
                    invalidate();
                    if (listener != null) {
                        listener.onBinSelected(cell.product());
                    }
                    performClick();
                    return true;
                }
            }
        }
        return event.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(event);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
