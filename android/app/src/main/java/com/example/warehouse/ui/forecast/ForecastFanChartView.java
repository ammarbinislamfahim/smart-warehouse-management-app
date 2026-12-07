package com.example.warehouse.ui.forecast;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import java.util.Collections;
import java.util.List;

import com.example.warehouse.model.WarehouseSimulation.DayBand;

/**
 * Custom Canvas P10 / P50 / P90 stochastic fan chart for Monte Carlo forecast bands.
 */
public class ForecastFanChartView extends View {
    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint medianPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint axisPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private List<DayBand> bands = Collections.emptyList();

    public ForecastFanChartView(Context context, AttributeSet attrs) {
        super(context, attrs);
        float d = context.getResources().getDisplayMetrics().density;
        bandPaint.setColor(0x402563EB);
        bandPaint.setStyle(Paint.Style.FILL);
        medianPaint.setColor(0xFF1D4ED8);
        medianPaint.setStyle(Paint.Style.STROKE);
        medianPaint.setStrokeWidth(2.5f * d);
        axisPaint.setColor(0xFF94A3B8);
        axisPaint.setStrokeWidth(1f * d);
        labelPaint.setTextSize(10f * d);
        labelPaint.setColor(0xFF64748B);
    }

    public void setBands(List<DayBand> bands) {
        this.bands = bands == null ? Collections.emptyList() : bands;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bands.size() < 2) return;
        float d = getResources().getDisplayMetrics().density;
        float left = 36f * d;
        float right = getWidth() - 12f * d;
        float top = 12f * d;
        float bottom = getHeight() - 24f * d;
        float w = Math.max(1f, right - left);
        float h = Math.max(1f, bottom - top);

        int maxStock = 1;
        for (var b : bands) {
            maxStock = Math.max(maxStock, b.p90());
        }

        canvas.drawLine(left, top, left, bottom, axisPaint);
        canvas.drawLine(left, bottom, right, bottom, axisPaint);
        canvas.drawText(String.valueOf(maxStock), 4f * d, top + 10f * d, labelPaint);
        canvas.drawText("0", 12f * d, bottom, labelPaint);
        canvas.drawText("Day 0", left, getHeight() - 6f * d, labelPaint);
        canvas.drawText("Day " + (bands.size() - 1), right - 38f * d, getHeight() - 6f * d, labelPaint);

        Path fan = new Path();
        Path median = new Path();
        int last = bands.size() - 1;
        for (int i = 0; i < bands.size(); i++) {
            float x = left + (i / (float) last) * w;
            float y90 = bottom - (bands.get(i).p90() / (float) maxStock) * h;
            float y50 = bottom - (bands.get(i).p50() / (float) maxStock) * h;
            if (i == 0) {
                fan.moveTo(x, y90);
                median.moveTo(x, y50);
            } else {
                fan.lineTo(x, y90);
                median.lineTo(x, y50);
            }
        }
        for (int i = last; i >= 0; i--) {
            float x = left + (i / (float) last) * w;
            float y10 = bottom - (bands.get(i).p10() / (float) maxStock) * h;
            fan.lineTo(x, y10);
        }
        fan.close();
        canvas.drawPath(fan, bandPaint);
        canvas.drawPath(median, medianPaint);
    }
}
