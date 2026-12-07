package view;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import model.Product;
import model.StockMovement;

/**
 * Custom interactive JavaFX Canvas charts for the Overview admin dashboard:
 * 1) Category Valuation vs Cost comparison bars with hover crosshair & tooltip
 * 2) 7-Day Inbound vs Outbound smooth cubic-bezier spline area chart
 * 3) Proportional Inventory Health stacked meter
 */
public final class AdminCharts {
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("MMM dd");

    public enum ChartMode {
        VALUATION,
        MOVEMENT_FLOW
    }

    public record CategoryPoint(String category, BigDecimal retail, BigDecimal cost, int units) {
    }

    public record DayFlowPoint(LocalDate date, int inbound, int outbound) {
    }

    private AdminCharts() {
    }

    /**
     * Resizable interactive primary chart pane supporting Valuation Bars and 7-Day Spline Flow.
     */
    public static class PrimaryAnalyticsPane extends Pane {
        private final Canvas canvas = new Canvas();
        private ChartMode mode = ChartMode.VALUATION;
        private List<CategoryPoint> categories = List.of();
        private List<DayFlowPoint> flowPoints = List.of();
        private boolean darkMode = false;
        private int hoveredIndex = -1;
        private double mouseX = -1;
        private double mouseY = -1;

        public PrimaryAnalyticsPane() {
            setMinWidth(0);
            getChildren().add(canvas);
            canvas.widthProperty().bind(widthProperty());
            canvas.heightProperty().bind(heightProperty());

            widthProperty().addListener((o, a, b) -> redraw());
            heightProperty().addListener((o, a, b) -> redraw());

            canvas.setOnMouseMoved(e -> {
                mouseX = e.getX();
                mouseY = e.getY();
                hoveredIndex = computeHoverIndex(mouseX);
                redraw();
            });
            canvas.setOnMouseExited(e -> {
                hoveredIndex = -1;
                mouseX = -1;
                mouseY = -1;
                redraw();
            });
        }

        public void setMode(ChartMode mode) {
            this.mode = mode;
            this.hoveredIndex = -1;
            redraw();
        }

        public void setDarkMode(boolean dark) {
            this.darkMode = dark;
            redraw();
        }

        public void setData(List<Product> products, List<StockMovement> movements) {
            // Aggregate retail & cost valuation by category
            Map<String, CategoryPoint> catMap = new LinkedHashMap<>();
            for (var p : products) {
                var prev = catMap.get(p.category());
                if (prev == null) {
                    catMap.put(p.category(), new CategoryPoint(p.category(), p.stockValue(), p.costValue(), p.quantity()));
                } else {
                    catMap.put(p.category(), new CategoryPoint(
                            p.category(),
                            prev.retail().add(p.stockValue()),
                            prev.cost().add(p.costValue()),
                            prev.units() + p.quantity()
                    ));
                }
            }
            this.categories = catMap.values().stream()
                    .sorted((a, b) -> b.retail().compareTo(a.retail()))
                    .limit(7)
                    .toList();

            // Aggregate 7-day inbound vs outbound movement flow
            LocalDate today = LocalDate.now();
            Map<LocalDate, int[]> daily = new LinkedHashMap<>();
            for (int i = 6; i >= 0; i--) {
                daily.put(today.minusDays(i), new int[]{0, 0});
            }
            for (var m : movements) {
                if (m.createdAt() == null) {
                    continue;
                }
                LocalDate d = m.createdAt().toLocalDate();
                int[] bucket = daily.get(d);
                if (bucket != null) {
                    if (m.quantityDelta() >= 0) {
                        bucket[0] += m.quantityDelta();
                    } else {
                        bucket[1] += Math.abs(m.quantityDelta());
                    }
                }
            }
            var pts = new ArrayList<DayFlowPoint>(7);
            for (var entry : daily.entrySet()) {
                pts.add(new DayFlowPoint(entry.getKey(), entry.getValue()[0], entry.getValue()[1]));
            }
            this.flowPoints = pts;
            redraw();
        }

        private int computeHoverIndex(double x) {
            double padL = 68;
            double padR = 20;
            double plotW = Math.max(10, getWidth() - padL - padR);
            if (x < padL || x > padL + plotW) {
                return -1;
            }
            if (mode == ChartMode.VALUATION) {
                if (categories.isEmpty()) {
                    return -1;
                }
                double slotW = plotW / categories.size();
                return Math.min(categories.size() - 1, Math.max(0, (int) ((x - padL) / slotW)));
            } else {
                if (flowPoints.size() < 2) {
                    return -1;
                }
                double step = plotW / (flowPoints.size() - 1);
                return Math.min(flowPoints.size() - 1, Math.max(0, (int) Math.round((x - padL) / step)));
            }
        }

        public void redraw() {
            double w = getWidth();
            double h = getHeight();
            if (w <= 20 || h <= 20) {
                return;
            }
            GraphicsContext g = canvas.getGraphicsContext2D();
            g.clearRect(0, 0, w, h);

            if (mode == ChartMode.VALUATION) {
                drawValuationChart(g, w, h);
            } else {
                drawFlowSplineChart(g, w, h);
            }
        }

        private void drawValuationChart(GraphicsContext g, double w, double h) {
            double padL = 68;
            double padR = 20;
            double padT = 18;
            double padB = 38;
            double plotW = Math.max(40, w - padL - padR);
            double plotH = Math.max(40, h - padT - padB);

            double maxVal = categories.stream()
                    .mapToDouble(c -> c.retail().doubleValue())
                    .max().orElse(1000.0);
            maxVal = niceCeiling(maxVal);

            drawHorizontalGrid(g, padL, padT, plotW, plotH, maxVal, true);

            if (categories.isEmpty()) {
                drawEmptyHint(g, w, h, "No category valuation data available");
                return;
            }

            double slotW = plotW / categories.size();
            double barW = Math.min(26, Math.max(10, slotW * 0.28));
            double gap = 4;

            for (int i = 0; i < categories.size(); i++) {
                var c = categories.get(i);
                double center = padL + slotW * (i + 0.5);
                boolean hovered = (i == hoveredIndex);

                if (hovered) {
                    g.setFill(Color.web(darkMode ? "#1e293b" : "#f1f5f9"));
                    g.fillRoundRect(padL + slotW * i + 4, padT, slotW - 8, plotH, 6, 6);
                }

                double retailH = Math.max(2, (c.retail().doubleValue() / maxVal) * plotH);
                double costH = Math.max(2, (c.cost().doubleValue() / maxVal) * plotH);

                // Retail bar (Stock Emerald accent)
                double rx = center - barW - gap / 2.0;
                double ry = padT + plotH - retailH;
                g.setFill(hovered ? Color.web("#059669") : Color.web(darkMode ? "#10b981" : "#047857"));
                g.fillRoundRect(rx, ry, barW, retailH, 4, 4);

                // Cost basis bar (Muted neutral slate)
                double cx = center + gap / 2.0;
                double cy = padT + plotH - costH;
                g.setFill(hovered ? Color.web("#64748b") : Color.web(darkMode ? "#334155" : "#cbd5e1"));
                g.fillRoundRect(cx, cy, barW, costH, 4, 4);

                // Category label
                g.setFill(hovered ? Color.web(darkMode ? "#f8fafc" : "#0f172a") : Color.web("#94a3b8"));
                g.setFont(Font.font("Inter", 11));
                g.setTextAlign(TextAlignment.CENTER);
                String label = c.category().length() > 13 ? c.category().substring(0, 12) + "…" : c.category();
                g.fillText(label, center, padT + plotH + 18);
            }

            if (hoveredIndex >= 0 && hoveredIndex < categories.size()) {
                var c = categories.get(hoveredIndex);
                BigDecimal margin = c.retail().subtract(c.cost());
                String pct = c.retail().compareTo(BigDecimal.ZERO) > 0
                        ? margin.multiply(BigDecimal.valueOf(100))
                        .divide(c.retail(), 1, RoundingMode.HALF_UP) + "%"
                        : "0%";
                drawTooltip(g, w, h, mouseX, mouseY,
                        c.category() + " (" + c.units() + " units)",
                        "Retail: " + UiFormat.money(c.retail()),
                        "Cost: " + UiFormat.money(c.cost()) + " · Margin " + pct);
            }
        }

        private void drawFlowSplineChart(GraphicsContext g, double w, double h) {
            double padL = 68;
            double padR = 20;
            double padT = 18;
            double padB = 38;
            double plotW = Math.max(40, w - padL - padR);
            double plotH = Math.max(40, h - padT - padB);

            double maxVal = flowPoints.stream()
                    .mapToDouble(p -> Math.max(p.inbound(), p.outbound()))
                    .max().orElse(20.0);
            maxVal = niceCeiling(Math.max(10.0, maxVal));

            drawHorizontalGrid(g, padL, padT, plotW, plotH, maxVal, false);

            if (flowPoints.size() < 2) {
                drawEmptyHint(g, w, h, "No movement history in the last 7 days");
                return;
            }

            int n = flowPoints.size();
            double stepX = plotW / (n - 1);
            double[] xs = new double[n];
            double[] inY = new double[n];
            double[] outY = new double[n];
            for (int i = 0; i < n; i++) {
                xs[i] = padL + i * stepX;
                inY[i] = padT + plotH - (flowPoints.get(i).inbound() / maxVal) * plotH;
                outY[i] = padT + plotH - (flowPoints.get(i).outbound() / maxVal) * plotH;
            }

            // Soft area fill under Inbound curve
            g.beginPath();
            g.moveTo(xs[0], padT + plotH);
            g.lineTo(xs[0], inY[0]);
            traceSmoothCurve(g, xs, inY);
            g.lineTo(xs[n - 1], padT + plotH);
            g.closePath();
            g.setFill(Color.rgb(4, 120, 87, 0.10));
            g.fill();

            // Outbound dashed/slate curve
            g.beginPath();
            g.moveTo(xs[0], outY[0]);
            traceSmoothCurve(g, xs, outY);
            g.setStroke(Color.web("#64748b"));
            g.setLineWidth(2.0);
            g.stroke();

            // Inbound primary emerald curve
            g.beginPath();
            g.moveTo(xs[0], inY[0]);
            traceSmoothCurve(g, xs, inY);
            g.setStroke(Color.web("#047857"));
            g.setLineWidth(2.4);
            g.stroke();

            // Vertical crosshair on hover
            if (hoveredIndex >= 0 && hoveredIndex < n) {
                g.setStroke(Color.web("#cbd5e1"));
                g.setLineWidth(1.0);
                g.setLineDashes(4, 4);
                g.strokeLine(xs[hoveredIndex], padT, xs[hoveredIndex], padT + plotH);
                g.setLineDashes();
            }

            // Data point markers and day labels
            g.setFont(Font.font("JetBrains Mono", 10.5));
            g.setTextAlign(TextAlignment.CENTER);
            for (int i = 0; i < n; i++) {
                boolean hov = (i == hoveredIndex);
                double r = hov ? 4.5 : 3.0;
                g.setFill(Color.web("#ffffff"));
                g.fillOval(xs[i] - r - 1, inY[i] - r - 1, (r + 1) * 2, (r + 1) * 2);
                g.setFill(Color.web("#047857"));
                g.fillOval(xs[i] - r, inY[i] - r, r * 2, r * 2);

                g.setFill(Color.web("#64748b"));
                g.fillOval(xs[i] - (r - 0.5), outY[i] - (r - 0.5), (r - 0.5) * 2, (r - 0.5) * 2);

                g.setFill(hov ? Color.web("#0f172a") : Color.web("#64748b"));
                g.fillText(DAY_FMT.format(flowPoints.get(i).date()), xs[i], padT + plotH + 18);
            }

            if (hoveredIndex >= 0 && hoveredIndex < n) {
                var p = flowPoints.get(hoveredIndex);
                drawTooltip(g, w, h, xs[hoveredIndex], Math.min(inY[hoveredIndex], outY[hoveredIndex]),
                        DAY_FMT.format(p.date()),
                        "Inbound: +" + p.inbound() + " units",
                        "Outbound: -" + p.outbound() + " units");
            }
        }

        private void traceSmoothCurve(GraphicsContext g, double[] xs, double[] ys) {
            for (int i = 0; i < xs.length - 1; i++) {
                double midX = (xs[i] + xs[i + 1]) / 2.0;
                g.bezierCurveTo(midX, ys[i], midX, ys[i + 1], xs[i + 1], ys[i + 1]);
            }
        }

        private void drawHorizontalGrid(
                GraphicsContext g,
                double padL, double padT, double plotW, double plotH,
                double maxVal, boolean moneyAxis
        ) {
            int ticks = 4;
            g.setFont(Font.font("JetBrains Mono", 10.5));
            g.setTextAlign(TextAlignment.RIGHT);
            for (int t = 0; t <= ticks; t++) {
                double frac = (double) t / ticks;
                double y = padT + plotH - frac * plotH;
                g.setStroke(t == 0
                        ? Color.web(darkMode ? "#334155" : "#cbd5e1")
                        : Color.web(darkMode ? "#1e293b" : "#eef2f6"));
                g.setLineWidth(1.0);
                g.strokeLine(padL, y, padL + plotW, y);

                double val = frac * maxVal;
                String lbl = moneyAxis ? formatCompactTk(val) : String.valueOf((int) Math.round(val));
                g.setFill(Color.web(darkMode ? "#94a3b8" : "#64748b"));
                g.fillText(lbl, padL - 8, y + 3.5);
            }
        }

        private void drawTooltip(
                GraphicsContext g,
                double w, double h,
                double anchorX, double anchorY,
                String title, String line1, String line2
        ) {
            double boxW = 196;
            double boxH = 64;
            double tx = (anchorX + boxW + 18 > w) ? anchorX - boxW - 12 : anchorX + 12;
            double ty = Math.max(8, Math.min(h - boxH - 8, anchorY - boxH / 2.0));

            g.setFill(Color.web("#0f172a"));
            g.fillRoundRect(tx, ty, boxW, boxH, 8, 8);
            g.setStroke(Color.web("#334155"));
            g.setLineWidth(1);
            g.strokeRoundRect(tx, ty, boxW, boxH, 8, 8);

            g.setTextAlign(TextAlignment.LEFT);
            g.setFill(Color.WHITE);
            g.setFont(Font.font("Inter", 11.5));
            g.fillText(title, tx + 10, ty + 19);
            g.setFill(Color.web("#6ee7b7"));
            g.setFont(Font.font("JetBrains Mono", 11));
            g.fillText(line1, tx + 10, ty + 37);
            g.setFill(Color.web("#cbd5e1"));
            g.fillText(line2, tx + 10, ty + 53);
        }

        private void drawEmptyHint(GraphicsContext g, double w, double h, String text) {
            g.setFill(Color.web("#64748b"));
            g.setFont(Font.font("Inter", 12));
            g.setTextAlign(TextAlignment.CENTER);
            g.fillText(text, w / 2.0, h / 2.0);
        }

        private static double niceCeiling(double val) {
            if (val <= 10) {
                return 10;
            }
            double pow = Math.pow(10, Math.floor(Math.log10(val)));
            double norm = val / pow;
            double nice;
            if (norm <= 1.2) {
                nice = 1.2;
            } else if (norm <= 2.0) {
                nice = 2.0;
            } else if (norm <= 5.0) {
                nice = 5.0;
            } else {
                nice = 10.0;
            }
            return nice * pow;
        }

        private static String formatCompactTk(double val) {
            if (val >= 100000) {
                return String.format("Tk %.0fk", val / 1000.0);
            }
            if (val >= 1000) {
                return String.format("Tk %.1fk", val / 1000.0);
            }
            return String.format("Tk %.0f", val);
        }
    }

    /**
     * Compact proportional stacked health bar (Healthy vs Low/Expiring vs Expired).
     */
    public static class HealthBarPane extends Pane {
        private final Canvas canvas = new Canvas();
        private int healthy;
        private int attention;
        private int expired;

        public HealthBarPane() {
            setPrefHeight(10);
            setMinHeight(10);
            setMaxHeight(10);
            getChildren().add(canvas);
            canvas.widthProperty().bind(widthProperty());
            canvas.heightProperty().bind(heightProperty());
            widthProperty().addListener((o, a, b) -> redraw());
        }

        public void setCounts(int healthy, int attention, int expired) {
            this.healthy = Math.max(0, healthy);
            this.attention = Math.max(0, attention);
            this.expired = Math.max(0, expired);
            redraw();
        }

        private void redraw() {
            double w = getWidth();
            double h = getHeight();
            if (w <= 4 || h <= 2) {
                return;
            }
            GraphicsContext g = canvas.getGraphicsContext2D();
            g.clearRect(0, 0, w, h);

            int total = healthy + attention + expired;
            if (total == 0) {
                g.setFill(Color.web("#e2e8ea"));
                g.fillRoundRect(0, 0, w, h, 5, 5);
                return;
            }
            double wOk = (healthy / (double) total) * w;
            double wWarn = (attention / (double) total) * w;
            double wBad = Math.max(0, w - wOk - wWarn);

            double x = 0;
            if (wOk > 0) {
                g.setFill(Color.web("#047857"));
                g.fillRoundRect(x, 0, wOk, h, 4, 4);
                x += wOk;
            }
            if (wWarn > 0) {
                g.setFill(Color.web("#d97706"));
                g.fillRoundRect(x, 0, wWarn, h, 4, 4);
                x += wWarn;
            }
            if (wBad > 0) {
                g.setFill(Color.web("#dc2626"));
                g.fillRoundRect(x, 0, wBad, h, 4, 4);
            }
        }
    }
}
