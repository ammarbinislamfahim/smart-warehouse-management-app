package com.example.warehouse.ui.forecast;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;
import java.util.List;

import com.example.warehouse.model.WarehouseSimulation.DayBand;

/**
 * Custom Canvas P10 / P50 / P90 stochastic fan chart with gridlines, reorder marker, and lead-time line.
 */
public class ForecastFanChartView extends View {
    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint medianPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint reorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint leadPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<DayBand> bands = Collections.emptyList();
    private int reorderLevel = 0;
    private int effectiveLeadDays = -1;

    public ForecastFanChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float d = context.getResources().getDisplayMetrics().density;

        bandPaint.setColor(0x30059669);
        bandPaint.setStyle(Paint.Style.FILL);

        medianPaint.setColor(0xFF047857);
        medianPaint.setStyle(Paint.Style.STROKE);
        medianPaint.setStrokeWidth(2.6f * d);

        boundPaint.setColor(0xFF0D9488);
        boundPaint.setStyle(Paint.Style.STROKE);
        boundPaint.setStrokeWidth(1.4f * d);
        boundPaint.setPathEffect(new DashPathEffect(new float[]{6f * d, 4f * d}, 0));

        reorderPaint.setColor(0xFFD97706);
        reorderPaint.setStyle(Paint.Style.STROKE);
        reorderPaint.setStrokeWidth(1.5f * d);
        reorderPaint.setPathEffect(new DashPathEffect(new float[]{8f * d, 5f * d}, 0));

        leadPaint.setColor(0xFF64748B);
        leadPaint.setStyle(Paint.Style.STROKE);
        leadPaint.setStrokeWidth(1.2f * d);
        leadPaint.setPathEffect(new DashPathEffect(new float[]{4f * d, 4f * d}, 0));

        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(1f * d);

        axisPaint.setStyle(Paint.Style.STROKE);
        axisPaint.setStrokeWidth(1.4f * d);

        labelPaint.setTextSize(10f * d);
    }

    public void setForecast(List<DayBand> bands, int reorderLevel, int effectiveLeadDays) {
        this.bands = bands == null ? Collections.emptyList() : bands;
        this.reorderLevel = Math.max(0, reorderLevel);
        this.effectiveLeadDays = effectiveLeadDays;
        invalidate();
    }

    public void setBands(List<DayBand> bands) {
        setForecast(bands, 0, -1);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = getResources().getDisplayMetrics().density;
        float left = 38f * d;
        float right = getWidth() - 12f * d;
        float top = 22f * d;
        float bottom = getHeight() - 24f * d;
        float w = Math.max(1f, right - left);
        float h = Math.max(1f, bottom - top);

        boolean night = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        gridPaint.setColor(night ? 0xFF334155 : 0xFFE2E8F0);
        axisPaint.setColor(night ? 0xFF64748B : 0xFF94A3B8);
        labelPaint.setColor(night ? 0xFF94A3B8 : 0xFF475569);
        medianPaint.setColor(night ? 0xFF34D399 : 0xFF047857);

        int maxStock = Math.max(10, reorderLevel + 5);
        for (var b : bands) {
            maxStock = Math.max(maxStock, b.p90());
        }

        // Horizontal gridlines (0%, 25%, 50%, 75%, 100%)
        for (int t = 0; t <= 4; t++) {
            float frac = t / 4f;
            float y = bottom - frac * h;
            canvas.drawLine(left, y, right, y, t == 0 ? axisPaint : gridPaint);
            canvas.drawText(String.valueOf(Math.round(frac * maxStock)), 4f * d, y + 3.5f * d, labelPaint);
        }

        // Vertical gridlines
        int last = Math.max(1, bands.size() - 1);
        int step = Math.max(1, last / 4);
        for (int i = 0; i <= last; i += step) {
            float x = left + (i / (float) last) * w;
            canvas.drawLine(x, top, x, bottom, i == 0 ? axisPaint : gridPaint);
            canvas.drawText("D" + i, x - 6f * d, getHeight() - 6f * d, labelPaint);
        }

        if (bands.size() < 2) {
            canvas.drawText("Select SKU to run forecast", left + 12f * d, top + h / 2f, labelPaint);
            return;
        }

        // Reorder threshold horizontal line
        if (reorderLevel > 0) {
            float ry = bottom - (reorderLevel / (float) maxStock) * h;
            canvas.drawLine(left, ry, right, ry, reorderPaint);
        }

        // Effective supplier lead time marker
        if (effectiveLeadDays > 0 && effectiveLeadDays <= last) {
            float lx = left + (effectiveLeadDays / (float) last) * w;
            canvas.drawLine(lx, top, lx, bottom, leadPaint);
            canvas.drawText("Lead " + effectiveLeadDays + "d", lx + 3f * d, top + 11f * d, labelPaint);
        }

        Path fan = new Path();
        Path median = new Path();
        Path upper = new Path();
        Path lower = new Path();
        for (int i = 0; i < bands.size(); i++) {
            float x = left + (i / (float) last) * w;
            float y90 = bottom - (bands.get(i).p90() / (float) maxStock) * h;
            float y50 = bottom - (bands.get(i).p50() / (float) maxStock) * h;
            float y10 = bottom - (bands.get(i).p10() / (float) maxStock) * h;
            if (i == 0) {
                fan.moveTo(x, y90);
                upper.moveTo(x, y90);
                median.moveTo(x, y50);
                lower.moveTo(x, y10);
            } else {
                fan.lineTo(x, y90);
                upper.lineTo(x, y90);
                median.lineTo(x, y50);
                lower.lineTo(x, y10);
            }
        }
        for (int i = last; i >= 0; i--) {
            float x = left + (i / (float) last) * w;
            float y10 = bottom - (bands.get(i).p10() / (float) maxStock) * h;
            fan.lineTo(x, y10);
        }
        fan.close();
        canvas.drawPath(fan, bandPaint);
        canvas.drawPath(upper, boundPaint);
        canvas.drawPath(lower, boundPaint);
        canvas.drawPath(median, medianPaint);

        canvas.drawText("P90 / P50 / P10 · Reorder: " + reorderLevel, left, 13f * d, labelPaint);
    }
}
