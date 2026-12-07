package view;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import model.Product;
import model.WarehouseSimulation.DayBand;
import model.WarehouseSimulation.ForecastResult;
import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Monte Carlo Stochastic Demand Forecast & Supply-Crisis Stress Test Lab.
 */
public class ForecastView {
    private final ResponsiveSplitPane root;

    public final ComboBox<Product> skuSelector = new ComboBox<>();
    public final Slider demandSurgeSlider = new Slider(0, 100, 15);
    public final Slider supplierDelaySlider = new Slider(0, 14, 2);
    private final Label surgeValueLabel = new Label("+15% demand");
    private final Label delayValueLabel = new Label("+2d supplier delay");

    private final Label stockoutProbLabel = new Label("0.0%");
    private final Label riskTkLabel = new Label("Tk 0.00");
    private final Label leadDaysLabel = new Label("0 days");
    private final Label medianEndLabel = new Label("0 units");

    private final Pane fanHolder = new Pane();
    private final Canvas fanCanvas = new Canvas();
    private final TableView<ForecastResult> riskTable = new TableView<>();

    private ForecastResult activeForecast;
    private int hoverDay = -1;
    private boolean darkMode = false;

    public void setDarkMode(boolean dark) {
        this.darkMode = dark;
        redrawFanChart();
    }

    public ForecastView() {
        root = new ResponsiveSplitPane(buildChartAndTable(), buildCrisisControls(), 310);
    }

    public Node getRoot() {
        return root;
    }

    public void setSkuOptions(List<Product> products) {
        var current = skuSelector.getValue();
        skuSelector.setItems(FXCollections.observableArrayList(products));
        if (current != null && products.stream().anyMatch(p -> p.id().equals(current.id()))) {
            skuSelector.setValue(products.stream().filter(p -> p.id().equals(current.id())).findFirst().orElse(null));
        } else if (!products.isEmpty()) {
            // Default to an in-stock SKU with a visible multi-day trajectory instead of a depleted SKU
            var initial = products.stream()
                    .filter(p -> !p.isExpired() && p.quantity() > p.reorderLevel())
                    .findFirst()
                    .orElse(products.getFirst());
            skuSelector.setValue(initial);
        }
    }

    public void showResults(ForecastResult selected, List<ForecastResult> allRisks) {
        this.activeForecast = selected;
        if (selected != null) {
            stockoutProbLabel.setText(String.format("%.1f%%", selected.stockoutProbabilityPct()));
            riskTkLabel.setText(UiFormat.money(selected.revenueAtRiskTk()));
            leadDaysLabel.setText(selected.effectiveLeadDays() + " days");
            medianEndLabel.setText(selected.medianStockAtHorizon() + " units");
        }
        riskTable.setItems(FXCollections.observableArrayList(allRisks));
        redrawFanChart();
    }

    private VBox buildChartAndTable() {
        var title = new Label("Monte Carlo P10 / P50 / P90 Stock Trajectory (2,000 trials)");
        title.getStyleClass().add("section-title");
        var sub = new Label("Shaded area shows 80% confidence band; vertical marker marks stressed supplier delivery arrival");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        fanHolder.getChildren().add(fanCanvas);
        fanCanvas.widthProperty().bind(fanHolder.widthProperty());
        fanCanvas.heightProperty().bind(fanHolder.heightProperty());
        fanHolder.setMinWidth(0);
        fanHolder.setMaxWidth(Double.MAX_VALUE);
        fanHolder.setMinHeight(240);
        fanHolder.setPrefHeight(270);
        fanHolder.widthProperty().addListener((o, a, b) -> redrawFanChart());
        fanHolder.heightProperty().addListener((o, a, b) -> redrawFanChart());

        fanCanvas.setOnMouseMoved(e -> {
            if (activeForecast != null && fanHolder.getWidth() > 100) {
                double padL = 56;
                double plotW = fanHolder.getWidth() - padL - 20;
                double frac = (e.getX() - padL) / plotW;
                if (frac >= 0 && frac <= 1) {
                    hoverDay = (int) Math.round(frac * activeForecast.horizonDays());
                } else {
                    hoverDay = -1;
                }
                redrawFanChart();
            }
        });
        fanCanvas.setOnMouseExited(e -> {
            hoverDay = -1;
            redrawFanChart();
        });

        var chartCard = new VBox(8, new VBox(2, title, sub), fanHolder);
        chartCard.getStyleClass().add("card");

        var tableTitle = new Label("Company Stockout Risk Ranking (30-Day Horizon)");
        tableTitle.getStyleClass().add("section-title");

        riskTable.getColumns().add(UiFormat.monoColumn("SKU", 72, r -> r.product().id()));
        riskTable.getColumns().add(UiFormat.textColumn("Product", 150, r -> r.product().name()));
        riskTable.getColumns().add(UiFormat.numberColumn("On hand", 68, r -> String.valueOf(r.product().quantity())));
        riskTable.getColumns().add(UiFormat.badgeColumn("Stockout prob", 110,
                r -> String.format("%.1f%%", r.stockoutProbabilityPct()),
                r -> r.stockoutProbabilityPct() >= 60 ? "tone-danger"
                        : (r.stockoutProbabilityPct() >= 25 ? "tone-warn" : "tone-ok")));
        riskTable.getColumns().add(UiFormat.numberColumn("Lead time", 78, r -> r.effectiveLeadDays() + "d"));
        riskTable.getColumns().add(UiFormat.numberColumn("Revenue at risk", 120, r -> UiFormat.money(r.revenueAtRiskTk())));
        riskTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        riskTable.setPrefHeight(220);
        VBox.setVgrow(riskTable, Priority.ALWAYS);

        riskTable.getSelectionModel().selectedItemProperty().addListener((o, old, sel) -> {
            if (sel != null) {
                skuSelector.setValue(sel.product());
            }
        });

        var tableCard = new VBox(10, tableTitle, riskTable);
        tableCard.getStyleClass().add("card");
        VBox.setVgrow(tableCard, Priority.ALWAYS);

        var col = new VBox(14, chartCard, tableCard);
        return col;
    }

    private VBox buildCrisisControls() {
        var title = new Label("Supply Crisis Stress Simulator");
        title.getStyleClass().add("section-title");
        var sub = new Label("Simulate sudden demand spikes or Chattogram/Dhaka transit delays");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        UiFormat.configureProductCombo(skuSelector);
        skuSelector.setMaxWidth(Double.MAX_VALUE);

        demandSurgeSlider.setMajorTickUnit(25);
        demandSurgeSlider.setShowTickMarks(true);
        demandSurgeSlider.valueProperty().addListener((o, a, b) ->
                surgeValueLabel.setText("+" + Math.round(b.doubleValue()) + "% demand"));

        supplierDelaySlider.setMajorTickUnit(7);
        supplierDelaySlider.setShowTickMarks(true);
        supplierDelaySlider.valueProperty().addListener((o, a, b) ->
                delayValueLabel.setText("+" + Math.round(b.doubleValue()) + "d supplier delay"));

        surgeValueLabel.getStyleClass().add("mono-tag");
        delayValueLabel.getStyleClass().add("mono-tag");

        var metrics = new VBox(8,
                statRow("Stockout probability", stockoutProbLabel),
                statRow("Revenue at risk", riskTkLabel),
                statRow("Stressed lead time", leadDaysLabel),
                statRow("Median day-30 stock", medianEndLabel)
        );
        metrics.setPadding(new Insets(10));
        metrics.setStyle("-fx-background-color: #f8fafc; -fx-border-color: #e2e8ea; -fx-border-radius: 8; -fx-background-radius: 8;");

        var card = new VBox(10,
                new VBox(2, title, sub),
                UiFormat.fieldLabel("Focused SKU"), skuSelector,
                new HBox(8, UiFormat.fieldLabel("Demand surge"), UiFormat.spacer(), surgeValueLabel),
                demandSurgeSlider,
                new HBox(8, UiFormat.fieldLabel("Transit / supplier delay"), UiFormat.spacer(), delayValueLabel),
                supplierDelaySlider,
                metrics
        );
        card.getStyleClass().add("card");
        return card;
    }

    private HBox statRow(String label, Label value) {
        var l = new Label(label);
        l.getStyleClass().add("kpi-label");
        value.getStyleClass().add("mono-tag");
        var row = new HBox(8, l, UiFormat.spacer(), value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void redrawFanChart() {
        double w = fanCanvas.getWidth();
        double h = fanCanvas.getHeight();
        if (w <= 30 || h <= 30) {
            return;
        }
        GraphicsContext g = fanCanvas.getGraphicsContext2D();
        g.clearRect(0, 0, w, h);
        g.setLineWidth(1.0);
        g.setLineDashes();

        double padL = 56;
        double padR = 20;
        double padT = 26;
        double padB = 30;
        double plotW = Math.max(40, w - padL - padR);
        double plotH = Math.max(40, h - padT - padB);

        int horizon = activeForecast != null ? activeForecast.horizonDays() : 30;
        int maxStock = 50;
        if (activeForecast != null && !activeForecast.bands().isEmpty()) {
            maxStock = Math.max(10, activeForecast.bands().stream().mapToInt(DayBand::p90).max().orElse(10));
            maxStock = Math.max(maxStock, activeForecast.product().reorderLevel() + 5);
        }

        // Horizontal and vertical gridlines (always visible)
        g.setFont(Font.font("JetBrains Mono", 10));
        g.setTextAlign(TextAlignment.RIGHT);
        Color majorGrid = Color.web(darkMode ? "#475569" : "#94a3b8");
        Color minorGrid = Color.web(darkMode ? "#263344" : "#dbe3ec");
        Color axisText = Color.web(darkMode ? "#94a3b8" : "#475569");

        for (int t = 0; t <= 4; t++) {
            double frac = t / 4.0;
            double y = padT + plotH - frac * plotH;
            g.setStroke(t == 0 ? majorGrid : minorGrid);
            g.setLineWidth(t == 0 ? 1.3 : 1.0);
            g.strokeLine(padL, y, padL + plotW, y);
            g.setFill(axisText);
            g.fillText(String.valueOf((int) Math.round(frac * maxStock)), padL - 8, y + 3.5);
        }

        g.setTextAlign(TextAlignment.CENTER);
        for (int d = 0; d <= horizon; d += 5) {
            double x = padL + (d / (double) horizon) * plotW;
            g.setStroke(d == 0 ? majorGrid : minorGrid);
            g.setLineWidth(d == 0 ? 1.3 : 1.0);
            g.strokeLine(x, padT, x, padT + plotH);
            g.setFill(axisText);
            g.fillText("D" + d, x, padT + plotH + 16);
        }

        if (activeForecast == null || activeForecast.bands().isEmpty()) {
            g.setFill(axisText);
            g.fillText("No forecast data available", padL + plotW / 2.0, padT + plotH / 2.0);
            return;
        }

        var bands = activeForecast.bands();

        // Reorder level dashed line
        double reorderY = padT + plotH - (activeForecast.product().reorderLevel() / (double) maxStock) * plotH;
        g.setStroke(Color.web("#d97706"));
        g.setLineWidth(1.4);
        g.setLineDashes(5, 4);
        g.strokeLine(padL, reorderY, padL + plotW, reorderY);
        g.setLineDashes();

        // Effective supplier lead-time marker
        if (activeForecast.effectiveLeadDays() <= horizon) {
            double leadX = padL + (activeForecast.effectiveLeadDays() / (double) horizon) * plotW;
            g.setStroke(Color.web("#64748b"));
            g.setLineWidth(1.2);
            g.setLineDashes(3, 3);
            g.strokeLine(leadX, padT, leadX, padT + plotH);
            g.setLineDashes();
            g.setFill(axisText);
            g.setTextAlign(TextAlignment.LEFT);
            g.fillText("Lead " + activeForecast.effectiveLeadDays() + "d", leadX + 4, padT + 12);
        }

        // P10-P90 fan polygon + crisp P10 / P90 boundary curves
        int n = bands.size();
        double[] polyX = new double[n * 2];
        double[] polyY = new double[n * 2];
        double[] p90Y = new double[n];
        double[] p10Y = new double[n];
        double[] p50Y = new double[n];
        double[] xs = new double[n];
        for (int i = 0; i < n; i++) {
            double x = padL + (i / (double) horizon) * plotW;
            xs[i] = x;
            p90Y[i] = padT + plotH - (bands.get(i).p90() / (double) maxStock) * plotH;
            p50Y[i] = padT + plotH - (bands.get(i).p50() / (double) maxStock) * plotH;
            p10Y[i] = padT + plotH - (bands.get(i).p10() / (double) maxStock) * plotH;
            polyX[i] = x;
            polyY[i] = p90Y[i];
            polyX[2 * n - 1 - i] = x;
            polyY[2 * n - 1 - i] = p10Y[i];
        }
        g.setFill(Color.rgb(16, 185, 129, darkMode ? 0.22 : 0.16));
        g.fillPolygon(polyX, polyY, n * 2);

        g.setStroke(Color.web("#0d9488"));
        g.setLineWidth(1.3);
        g.setLineDashes(4, 3);
        g.strokePolyline(xs, p90Y, n);
        g.setStroke(Color.web("#0284c7"));
        g.strokePolyline(xs, p10Y, n);
        g.setLineDashes();

        // P50 median curve
        g.setStroke(Color.web(darkMode ? "#34d399" : "#047857"));
        g.setLineWidth(2.6);
        g.strokePolyline(xs, p50Y, n);
        g.setLineWidth(1.0);

        // Compact legend
        g.setTextAlign(TextAlignment.RIGHT);
        g.setFill(axisText);
        g.fillText("P90 / P50 / P10 · Reorder: " + activeForecast.product().reorderLevel(), padL + plotW, padT - 8);

        if (hoverDay >= 0 && hoverDay < bands.size()) {
            var b = bands.get(hoverDay);
            double hx = padL + (hoverDay / (double) horizon) * plotW;
            double hy = padT + plotH - (b.p50() / (double) maxStock) * plotH;
            g.setStroke(Color.web("#0f172a"));
            g.strokeLine(hx, padT, hx, padT + plotH);

            double tx = (hx + 160 > w) ? hx - 155 : hx + 10;
            g.setFill(Color.web("#0f172a"));
            g.fillRoundRect(tx, Math.max(8, hy - 28), 146, 54, 6, 6);
            g.setTextAlign(TextAlignment.LEFT);
            g.setFill(Color.WHITE);
            g.fillText("Day " + b.day() + " Forecast", tx + 8, Math.max(24, hy - 12));
            g.setFill(Color.web("#6ee7b7"));
            g.fillText("P50: " + b.p50() + " (" + b.p10() + "-" + b.p90() + ")", tx + 8, Math.max(40, hy + 4));
        }
    }
}
