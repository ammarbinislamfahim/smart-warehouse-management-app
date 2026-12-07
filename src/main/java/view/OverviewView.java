package view;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import model.Product;
import model.StockMovement;
import model.WarehouseAlgorithms.AbcEoqRow;
import model.WarehouseLocation;
import view.AdminCharts.ChartMode;
import view.AdminCharts.HealthBarPane;
import view.AdminCharts.PrimaryAnalyticsPane;

/**
 * Modern admin panel Overview: 4 KPIs, interactive Canvas spline/comparison charts,
 * segmented stock-health meter, facility capacity bars, and live ledger stream.
 */
public class OverviewView {
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("MMM dd, HH:mm");

    private final ScrollPane scrollRoot = new ScrollPane();
    private final VBox container = new VBox(16);
    private final GridPane kpiGrid = new GridPane();
    private final List<VBox> kpiCards = new java.util.ArrayList<>();
    private final Pane analyticsHost = new Pane();
    private final Pane bottomHost = new Pane();
    private VBox chartCard;
    private VBox queueCard;
    private VBox facilityCard;
    private VBox ledgerCard;
    private int lastKpiCols = -1;
    private boolean lastStacked = false;

    private final Label totalSkusValue = new Label("0");
    private final Label totalSkusMeta = new Label("0 total units");

    private final Label inventoryValue = new Label("Tk 0.00");
    private final Label inventoryCostMeta = new Label("Cost basis Tk 0.00");

    private final Label lowStockValue = new Label("0");
    private final Label lowStockMeta = new Label("At or below reorder level");

    private final Label expiryAlertValue = new Label("0");
    private final Label expiryAlertMeta = new Label("0 expired, 0 expiring soon");

    private final PrimaryAnalyticsPane primaryChart = new PrimaryAnalyticsPane();
    private final Button valuationTabBtn = new Button("Valuation & cost");
    private final Button flowTabBtn = new Button("7-day stock flow");
    private final Label legendPrimaryLabel = new Label("Retail value");
    private final Label legendSecondaryLabel = new Label("Cost basis");

    private final HealthBarPane healthBar = new HealthBarPane();
    private final Label healthCountsLabel = new Label("0 healthy · 0 attention · 0 expired");
    private final TableView<Product> attentionTable = new TableView<>();

    private final VBox facilityBarsBox = new VBox(10);
    private final Label abcMixLabel = new Label("ABC Pareto mix: loading");
    private final TableView<StockMovement> recentMovementsTable = new TableView<>();

    private Consumer<Product> onInspectProduct;

    public OverviewView() {
        container.setPadding(new Insets(20, 24, 24, 24));
        buildKpiCards();
        buildAnalyticsCards();
        buildBottomCards();
        container.getChildren().addAll(kpiGrid, analyticsHost, bottomHost);
        layoutForWidth(1200);

        scrollRoot.setContent(container);
        scrollRoot.setFitToWidth(true);
        scrollRoot.getStyleClass().add("overview-scroll");
        scrollRoot.widthProperty().addListener((o, a, b) -> layoutForWidth(b.doubleValue()));
    }

    private void layoutForWidth(double width) {
        if (width <= 0) {
            return;
        }
        int cols = width < 580 ? 1 : (width < 960 ? 2 : 4);
        if (cols != lastKpiCols) {
            lastKpiCols = cols;
            kpiGrid.getChildren().clear();
            kpiGrid.getColumnConstraints().clear();
            for (int c = 0; c < cols; c++) {
                var cc = new ColumnConstraints();
                cc.setPercentWidth(100.0 / cols);
                kpiGrid.getColumnConstraints().add(cc);
            }
            for (int i = 0; i < kpiCards.size(); i++) {
                kpiGrid.add(kpiCards.get(i), i % cols, i / cols);
            }
        }

        boolean stacked = width < 960;
        if (stacked != lastStacked || analyticsHost.getChildren().isEmpty()) {
            lastStacked = stacked;
            analyticsHost.getChildren().clear();
            bottomHost.getChildren().clear();

            if (stacked) {
                queueCard.setMinWidth(0);
                queueCard.setPrefWidth(Region.USE_COMPUTED_SIZE);
                facilityCard.setMinWidth(0);
                facilityCard.setPrefWidth(Region.USE_COMPUTED_SIZE);
                var col1 = new VBox(14, chartCard, queueCard);
                var col2 = new VBox(14, facilityCard, ledgerCard);
                col1.prefWidthProperty().bind(analyticsHost.widthProperty());
                col2.prefWidthProperty().bind(bottomHost.widthProperty());
                analyticsHost.getChildren().setAll(col1);
                bottomHost.getChildren().setAll(col2);
            } else {
                queueCard.setMinWidth(360);
                queueCard.setPrefWidth(410);
                facilityCard.setMinWidth(320);
                facilityCard.setPrefWidth(360);
                var row1 = new HBox(16, chartCard, queueCard);
                var row2 = new HBox(16, facilityCard, ledgerCard);
                HBox.setHgrow(chartCard, Priority.ALWAYS);
                HBox.setHgrow(ledgerCard, Priority.ALWAYS);
                row1.prefWidthProperty().bind(analyticsHost.widthProperty());
                row2.prefWidthProperty().bind(bottomHost.widthProperty());
                analyticsHost.getChildren().setAll(row1);
                bottomHost.getChildren().setAll(row2);
            }
        }

        double pad = width < 680 ? 12 : 20;
        container.setPadding(new Insets(pad, pad, 24, pad));
    }

    public Node getRoot() {
        return scrollRoot;
    }

    public void setOnInspectProduct(Consumer<Product> handler) {
        this.onInspectProduct = handler;
    }

    public void setDarkMode(boolean dark) {
        primaryChart.setDarkMode(dark);
    }

    public void render(
            List<Product> products,
            List<StockMovement> allMovements,
            List<StockMovement> recentMovements,
            List<WarehouseLocation> warehouses,
            Map<String, Integer> warehouseUnits,
            List<AbcEoqRow> abcRows,
            int pendingOrders
    ) {
        long totalUnits = products.stream().mapToLong(Product::quantity).sum();
        BigDecimal retailTotal = products.stream().map(Product::stockValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costTotal = products.stream().map(Product::costValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal margin = retailTotal.subtract(costTotal);
        String marginPct = retailTotal.compareTo(BigDecimal.ZERO) > 0
                ? margin.multiply(BigDecimal.valueOf(100)).divide(retailTotal, 1, RoundingMode.HALF_UP) + "%"
                : "0%";

        long lowCount = products.stream().filter(Product::isLowStock).count();
        long outCount = products.stream().filter(Product::isOutOfStock).count();
        long expiredCount = products.stream().filter(Product::isExpired).count();
        long expiringCount = products.stream().filter(Product::isExpiringSoon).count();

        totalSkusValue.setText(UiFormat.integer(products.size()));
        totalSkusMeta.setText(UiFormat.integer(totalUnits) + " units · " + pendingOrders + " pending orders");

        inventoryValue.setText(UiFormat.money(retailTotal));
        inventoryCostMeta.setText("Cost " + UiFormat.money(costTotal) + " · " + marginPct + " margin");

        lowStockValue.setText(UiFormat.integer(lowCount));
        lowStockMeta.setText(outCount + " out of stock");

        expiryAlertValue.setText(UiFormat.integer(expiredCount + expiringCount));
        expiryAlertMeta.setText(expiredCount + " expired · " + expiringCount + " within " + Product.EXPIRY_WARNING_DAYS + "d");

        primaryChart.setData(products, allMovements);

        int expiredInt = (int) expiredCount;
        int attentionInt = (int) products.stream()
                .filter(p -> !p.isExpired() && (p.isExpiringSoon() || p.isLowStock()))
                .count();
        int healthyInt = Math.max(0, products.size() - expiredInt - attentionInt);
        healthBar.setCounts(healthyInt, attentionInt, expiredInt);
        healthCountsLabel.setText(healthyInt + " healthy · " + attentionInt + " attention · " + expiredInt + " expired");

        var attention = products.stream()
                .filter(p -> p.isExpired() || p.isExpiringSoon() || p.isLowStock())
                .limit(12)
                .toList();
        attentionTable.setItems(FXCollections.observableArrayList(attention));

        renderFacilities(warehouses, warehouseUnits, abcRows);
        recentMovementsTable.setItems(FXCollections.observableArrayList(recentMovements));
    }

    private void renderFacilities(
            List<WarehouseLocation> warehouses,
            Map<String, Integer> warehouseUnits,
            List<AbcEoqRow> abcRows
    ) {
        facilityBarsBox.getChildren().clear();
        for (var w : warehouses) {
            int used = warehouseUnits.getOrDefault(w.id(), 0);
            double ratio = Math.min(1.0, used / (double) Math.max(1, w.capacity()));
            int pct = (int) Math.round(ratio * 100.0);

            var nameLbl = new Label(w.id() + " · " + w.name());
            nameLbl.getStyleClass().add("field-label");
            var statLbl = new Label(UiFormat.integer(used) + " / " + UiFormat.integer(w.capacity()) + " (" + pct + "%)");
            statLbl.getStyleClass().add("kpi-meta");
            var top = new HBox(8, nameLbl, UiFormat.spacer(), statLbl);

            var bar = new ProgressBar(ratio);
            bar.setMaxWidth(Double.MAX_VALUE);
            bar.getStyleClass().add("capacity-bar");

            facilityBarsBox.getChildren().add(new VBox(4, top, bar));
        }

        long aCount = abcRows.stream().filter(r -> "A".equals(r.abcClass())).count();
        long bCount = abcRows.stream().filter(r -> "B".equals(r.abcClass())).count();
        long cCount = abcRows.stream().filter(r -> "C".equals(r.abcClass())).count();
        abcMixLabel.setText("ABC Pareto tiers: " + aCount + " Class A · " + bCount + " Class B · " + cCount + " Class C");
    }

    private void buildKpiCards() {
        kpiGrid.setHgap(14);
        kpiGrid.setVgap(14);
        kpiCards.add(kpiCard("Active SKUs", totalSkusValue, totalSkusMeta));
        kpiCards.add(kpiCard("Inventory value", inventoryValue, inventoryCostMeta));
        kpiCards.add(kpiCard("Reorder attention", lowStockValue, lowStockMeta));
        kpiCards.add(kpiCard("Expiry alerts", expiryAlertValue, expiryAlertMeta));
    }

    private VBox kpiCard(String title, Label figure, Label meta) {
        var caption = new Label(title);
        caption.getStyleClass().add("kpi-label");
        figure.getStyleClass().add("kpi-value");
        meta.getStyleClass().add("kpi-meta");

        var card = new VBox(4, caption, figure, meta);
        card.getStyleClass().addAll("card", "kpi-card");
        return card;
    }

    private void buildAnalyticsCards() {
        var chartHeading = new Label("Inventory analytics");
        chartHeading.getStyleClass().add("section-title");
        var chartSub = new Label("Hover over categories or days for exact Tk valuation and flow");
        chartSub.getStyleClass().add("section-subtitle");

        valuationTabBtn.getStyleClass().addAll("seg-btn", "seg-active");
        flowTabBtn.getStyleClass().add("seg-btn");
        valuationTabBtn.setOnAction(e -> switchChartMode(ChartMode.VALUATION));
        flowTabBtn.setOnAction(e -> switchChartMode(ChartMode.MOVEMENT_FLOW));

        var segmented = new HBox(2, valuationTabBtn, flowTabBtn);
        segmented.getStyleClass().add("seg-group");

        var dot1 = new Circle(4);
        dot1.setStyle("-fx-fill: #047857;");
        var dot2 = new Circle(4);
        dot2.setStyle("-fx-fill: #94a3b8;");
        legendPrimaryLabel.getStyleClass().add("kpi-meta");
        legendSecondaryLabel.getStyleClass().add("kpi-meta");
        var legend = new HBox(12,
                new HBox(5, dot1, legendPrimaryLabel),
                new HBox(5, dot2, legendSecondaryLabel));
        legend.setAlignment(Pos.CENTER_LEFT);

        var header = ResponsiveLayout.responsiveToolbar(new VBox(2, chartHeading, chartSub), segmented);
        header.setHgap(12);

        primaryChart.setPrefHeight(220);
        primaryChart.setMinHeight(200);
        VBox.setVgrow(primaryChart, Priority.ALWAYS);

        chartCard = new VBox(10, header, legend, primaryChart);
        chartCard.getStyleClass().add("card");
        chartCard.setPrefHeight(320);

        var queueHeading = new Label("Stock health & priority queue");
        queueHeading.getStyleClass().add("section-title");
        healthCountsLabel.getStyleClass().add("section-subtitle");

        attentionTable.getColumns().add(UiFormat.monoColumn("SKU", 68, Product::id));
        attentionTable.getColumns().add(UiFormat.textColumn("Product", 120, Product::name));
        attentionTable.getColumns().add(UiFormat.badgeColumn("Issue", 105, this::issueLabel, this::issueTone));

        var inspectCol = new TableColumn<Product, String>("");
        inspectCol.setPrefWidth(68);
        inspectCol.setCellFactory(col -> new TableCell<>() {
            private final Button btn = new Button("Inspect");
            {
                btn.getStyleClass().add("btn-inline");
                btn.setOnAction(e -> {
                    var item = getTableRow() == null ? null : getTableRow().getItem();
                    if (item != null && onInspectProduct != null) {
                        onInspectProduct.accept(item);
                    }
                });
            }

            @Override
            protected void updateItem(String s, boolean empty) {
                super.updateItem(s, empty);
                setGraphic(empty ? null : btn);
            }
        });
        attentionTable.getColumns().add(inspectCol);
        attentionTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        attentionTable.setPlaceholder(new Label("All SKUs are healthy and stocked"));

        queueCard = new VBox(10, new VBox(4, queueHeading, healthBar, healthCountsLabel), attentionTable);
        queueCard.getStyleClass().add("card");
        queueCard.setPrefHeight(320);
        VBox.setVgrow(attentionTable, Priority.ALWAYS);
    }

    private void switchChartMode(ChartMode mode) {
        valuationTabBtn.getStyleClass().remove("seg-active");
        flowTabBtn.getStyleClass().remove("seg-active");
        if (mode == ChartMode.VALUATION) {
            valuationTabBtn.getStyleClass().add("seg-active");
            legendPrimaryLabel.setText("Retail value");
            legendSecondaryLabel.setText("Cost basis");
        } else {
            flowTabBtn.getStyleClass().add("seg-active");
            legendPrimaryLabel.setText("Inbound units");
            legendSecondaryLabel.setText("Outbound units");
        }
        primaryChart.setMode(mode);
    }

    private void buildBottomCards() {
        var facHeading = new Label("Facility utilization");
        facHeading.getStyleClass().add("section-title");
        abcMixLabel.getStyleClass().add("section-subtitle");

        facilityCard = new VBox(12, new VBox(2, facHeading, abcMixLabel), facilityBarsBox);
        facilityCard.getStyleClass().add("card");
        facilityCard.setPrefHeight(235);

        var ledHeading = new Label("Recent stock ledger");
        ledHeading.getStyleClass().add("section-title");
        var ledSub = new Label("Latest SHA-256 verified warehouse movements");
        ledSub.getStyleClass().add("section-subtitle");

        recentMovementsTable.getColumns().add(UiFormat.monoColumn("Time", 108,
                m -> m.createdAt() == null ? "-" : TS_FMT.format(m.createdAt())));
        recentMovementsTable.getColumns().add(UiFormat.monoColumn("SKU", 72, StockMovement::productId));
        recentMovementsTable.getColumns().add(UiFormat.textColumn("Product", 150, StockMovement::productName));
        recentMovementsTable.getColumns().add(UiFormat.badgeColumn("Type", 118,
                m -> m.type().label(),
                m -> switch (m.type()) {
                    case RECEIPT, RETURN -> "tone-ok";
                    case DISPATCH, TRANSFER -> "tone-neutral";
                    case ADJUSTMENT -> "tone-warn";
                    case EXPIRED_WRITEOFF -> "tone-danger";
                }));
        recentMovementsTable.getColumns().add(UiFormat.numberColumn("Delta", 64, StockMovement::formattedDelta));
        recentMovementsTable.getColumns().add(UiFormat.numberColumn("After", 64, m -> String.valueOf(m.quantityAfter())));
        recentMovementsTable.getColumns().add(UiFormat.monoColumn("Hash", 86, StockMovement::shortHash));
        recentMovementsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        recentMovementsTable.setPlaceholder(new Label("No stock movements recorded"));

        ledgerCard = new VBox(10, new VBox(2, ledHeading, ledSub), recentMovementsTable);
        ledgerCard.getStyleClass().add("card");
        ledgerCard.setPrefHeight(235);
        VBox.setVgrow(recentMovementsTable, Priority.ALWAYS);
    }

    private String issueLabel(Product p) {
        if (p.isExpired()) {
            return p.status();
        }
        if (p.isOutOfStock()) {
            return "Out of stock";
        }
        if (p.isLowStock()) {
            return "Low (" + p.quantity() + "/" + p.reorderLevel() + ")";
        }
        return p.status();
    }

    private String issueTone(Product p) {
        if (p.isExpired() || p.isOutOfStock()) {
            return "tone-danger";
        }
        return "tone-warn";
    }
}
