package view;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import view.ResponsiveLayout.ResponsiveSplitPane;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import model.AutoPilotEngine.AutoPilotReport;
import model.Order;
import model.Product;
import model.WarehouseAlgorithms.AbcEoqRow;
import model.WarehouseAlgorithms.BinCoord;
import model.WarehouseAlgorithms.PickRouteResult;
import model.WarehouseAlgorithms.PickStop;
import model.WarehouseAlgorithms.RestockItem;
import model.WarehouseAlgorithms.RestockPlan;

/**
 * Smart Ops workspace: ABC/EOQ classification, 0/1 Knapsack DP restock optimizer,
 * and 2-Opt warehouse floor pick-route visualizer on JavaFX Canvas.
 */
public class IntelligenceView {
    private final VBox root = new VBox(12);

    // Tab 1: ABC / EOQ
    public final TextField orderingCostField = new TextField("500");
    public final TextField holdingRateField = new TextField("20");
    public final Button recomputeAbcButton = new Button("Recalculate");
    private final Label abcSummaryLabel = new Label("Class A: 0 | Class B: 0 | Class C: 0 | Expiry risk: Tk 0.00");
    public final TableView<AbcEoqRow> abcTable = new TableView<>();

    // Tab 2: DP Restock Optimizer
    public final TextField budgetField = new TextField("45000");
    public final Button optimizeRestockButton = new Button("Run DP optimizer");
    public final Button createPoFromPlanButton = new Button("Generate Purchase Orders");
    private final Label dpCostLabel = new Label("Tk 0.00");
    private final Label dpMarginLabel = new Label("Tk 0.00");
    private final Label dpRemainingLabel = new Label("Tk 0.00");
    private final Label dpCountLabel = new Label("0 SKUs");
    public final TableView<RestockItem> restockTable = new TableView<>();

    // Tab 3: Floor Pick-Route Visualizer
    public final ComboBox<Order> dispatchOrderBox = new ComboBox<>();
    public final Button optimizeRouteButton = new Button("Optimize pick route");
    private final Label routeSummaryLabel = new Label("Select an order to compute shortest aisle route");
    public final TableView<PickStop> pickStopsTable = new TableView<>();
    private final Canvas floorCanvas = new Canvas(600, 390);

    // Tab 4: Autonomous Auto-Pilot
    public final CheckBox autoPoCheck = new CheckBox("Auto-generate POs for uncovered low stock");
    public final CheckBox quarantineExpiredCheck = new CheckBox("Quarantine & write off expired batches");
    public final Button runAutoPilotButton = new Button("Run Auto-Pilot");
    private final Label autoPilotSummaryLabel = new Label("Ready to audit expiry batches and uncovered reorder gaps");
    public final ListView<String> autoPilotLogList = new ListView<>();

    public IntelligenceView() {
        root.setPadding(new Insets(16, 24, 20, 24));

        var tabs = new TabPane(
                buildAbcTab(),
                buildDpRestockTab(),
                buildPickRouteTab(),
                buildAutoPilotTab()
        );
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        tabs.getStyleClass().add("ops-tabs");
        VBox.setVgrow(tabs, Priority.ALWAYS);

        root.getChildren().add(tabs);
    }

    public Node getRoot() {
        return root;
    }

    public void showAbcRows(List<AbcEoqRow> rows) {
        long aCount = rows.stream().filter(r -> "A".equals(r.abcClass())).count();
        long bCount = rows.stream().filter(r -> "B".equals(r.abcClass())).count();
        long cCount = rows.stream().filter(r -> "C".equals(r.abcClass())).count();
        BigDecimal risk = rows.stream()
                .map(AbcEoqRow::expiryRiskTk)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        abcSummaryLabel.setText(String.format(
                "Class A (top 80%% value): %d SKUs · Class B: %d SKUs · Class C: %d SKUs · Capital at expiry risk: %s",
                aCount, bCount, cCount, UiFormat.money(risk)));
        abcTable.setItems(FXCollections.observableArrayList(rows));
    }

    public void showRestockPlan(RestockPlan plan) {
        dpCostLabel.setText(UiFormat.money(plan.totalCost()));
        dpMarginLabel.setText(UiFormat.money(plan.projectedMargin()));
        dpRemainingLabel.setText(UiFormat.money(plan.remainingBudget()));
        dpCountLabel.setText(plan.items().size() + " SKUs selected");
        restockTable.setItems(FXCollections.observableArrayList(plan.items()));
    }

    public void setDispatchOrders(List<Order> orders) {
        var current = dispatchOrderBox.getValue();
        dispatchOrderBox.setItems(FXCollections.observableArrayList(orders));
        if (current != null && orders.stream().anyMatch(o -> o.id().equals(current.id()))) {
            dispatchOrderBox.setValue(orders.stream().filter(o -> o.id().equals(current.id())).findFirst().orElse(null));
        } else if (!orders.isEmpty()) {
            dispatchOrderBox.setValue(orders.getFirst());
        }
    }

    public void showAutoPilotReport(AutoPilotReport report) {
        autoPilotSummaryLabel.setText(String.format(
                "Quarantined: %d SKUs (%d units)  ·  Auto-POs created: %d (%d SKUs, %s)",
                report.expiredQuarantined(), report.expiredUnitsRemoved(),
                report.purchaseOrdersCreated(), report.skusRestocked(),
                UiFormat.money(report.totalPoSpendTk())));
        autoPilotLogList.setItems(FXCollections.observableArrayList(report.decisionLog()));
    }

    public void showPickRoute(PickRouteResult result, List<Product> allProducts, Map<String, Product> productMap) {
        pickStopsTable.setItems(FXCollections.observableArrayList(result.stops()));
        if (result.stops().isEmpty()) {
            routeSummaryLabel.setText("No pick stops for selected order");
        } else {
            routeSummaryLabel.setText(String.format(
                    "Optimized tour: %.1f m  ·  Unordered tour: %.1f m  ·  Walking saved: %.1f%%",
                    result.optimizedMeters(), result.naiveMeters(), result.savedPercent()));
        }
        drawFloorPlan(result, allProducts);
    }

    private Tab buildAbcTab() {
        orderingCostField.setPrefWidth(80);
        holdingRateField.setPrefWidth(65);
        recomputeAbcButton.getStyleClass().add("btn-accent");
        abcSummaryLabel.getStyleClass().add("section-subtitle");

        var controls = ResponsiveLayout.responsiveToolbar(
                UiFormat.fieldLabel("PO ordering cost (Tk)"), orderingCostField,
                UiFormat.fieldLabel("Annual holding (%)"), holdingRateField,
                recomputeAbcButton,
                abcSummaryLabel
        );

        abcTable.getColumns().add(UiFormat.monoColumn("SKU", 76, r -> r.product().id()));
        abcTable.getColumns().add(UiFormat.textColumn("Product name", 180, r -> r.product().name()));
        abcTable.getColumns().add(UiFormat.badgeColumn("ABC", 75, AbcEoqRow::abcClass,
                r -> switch (r.abcClass()) {
                    case "A" -> "tone-ok";
                    case "B" -> "tone-neutral";
                    default -> "tone-warn";
                }));
        abcTable.getColumns().add(UiFormat.numberColumn("Share %", 80, r -> String.format("%.1f%%", r.valueSharePercent())));
        abcTable.getColumns().add(UiFormat.numberColumn("Cum %", 80, r -> String.format("%.1f%%", r.cumulativePercent())));
        abcTable.getColumns().add(UiFormat.numberColumn("Stock value", 115, r -> UiFormat.money(r.product().stockValue())));
        abcTable.getColumns().add(UiFormat.numberColumn("EOQ (units)", 90, r -> String.valueOf(r.eoqUnits())));
        abcTable.getColumns().add(UiFormat.numberColumn("Days cover", 85, r -> r.daysOfCover() + "d"));
        abcTable.getColumns().add(UiFormat.numberColumn("Expiry risk", 115, r -> UiFormat.money(r.expiryRiskTk())));
        abcTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        abcTable.setPlaceholder(new Label("No inventory data to classify"));

        var card = new VBox(12, controls, abcTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(abcTable, Priority.ALWAYS);

        var wrap = new VBox(card);
        wrap.setPadding(new Insets(12, 0, 0, 0));
        VBox.setVgrow(card, Priority.ALWAYS);
        return new Tab("ABC & EOQ analysis", wrap);
    }

    private Tab buildDpRestockTab() {
        budgetField.setPrefWidth(130);
        optimizeRestockButton.getStyleClass().add("btn-primary");
        createPoFromPlanButton.getStyleClass().add("btn-accent");

        var controls = ResponsiveLayout.responsiveToolbar(
                UiFormat.fieldLabel("Procurement budget (Tk)"), budgetField,
                optimizeRestockButton,
                createPoFromPlanButton
        );

        var kpis = ResponsiveLayout.responsiveToolbar(
                metricCard("Allocated spend", dpCostLabel),
                metricCard("Projected profit", dpMarginLabel),
                metricCard("Remaining budget", dpRemainingLabel),
                metricCard("Optimal subset", dpCountLabel)
        );

        restockTable.getColumns().add(UiFormat.monoColumn("SKU", 76, r -> r.product().id()));
        restockTable.getColumns().add(UiFormat.textColumn("Product name", 180, r -> r.product().name()));
        restockTable.getColumns().add(UiFormat.numberColumn("On hand", 75, r -> String.valueOf(r.product().quantity())));
        restockTable.getColumns().add(UiFormat.numberColumn("Reorder qty", 90, r -> String.valueOf(r.recommendedQty())));
        restockTable.getColumns().add(UiFormat.numberColumn("Unit cost", 105, r -> UiFormat.money(r.unitCost())));
        restockTable.getColumns().add(UiFormat.numberColumn("Line cost", 115, r -> UiFormat.money(r.totalCost())));
        restockTable.getColumns().add(UiFormat.numberColumn("Projected margin", 125, r -> UiFormat.money(r.projectedMargin())));
        restockTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        restockTable.setPlaceholder(new Label("Enter a budget in Tk and run the 0/1 Knapsack DP optimizer"));

        var card = new VBox(12, controls, kpis, restockTable);
        card.getStyleClass().add("card");
        VBox.setVgrow(restockTable, Priority.ALWAYS);

        var wrap = new VBox(card);
        wrap.setPadding(new Insets(12, 0, 0, 0));
        VBox.setVgrow(card, Priority.ALWAYS);
        return new Tab("DP restock optimizer (0/1 Knapsack)", wrap);
    }

    private Tab buildPickRouteTab() {
        dispatchOrderBox.setPrefWidth(220);
        dispatchOrderBox.setMaxWidth(240);
        optimizeRouteButton.getStyleClass().add("btn-accent");
        routeSummaryLabel.getStyleClass().add("mono-tag");

        var controls = ResponsiveLayout.responsiveToolbar(
                UiFormat.fieldLabel("Order"), dispatchOrderBox,
                optimizeRouteButton,
                routeSummaryLabel
        );

        var mapTitle = new Label("Warehouse floorplan & 2-opt shortest path");
        mapTitle.getStyleClass().add("section-title");
        var mapSub = new Label("Aisle-metric shortest walk starting and ending at Loading Dock (0, 0)");
        mapSub.getStyleClass().add("section-subtitle");
        var canvasScroll = new javafx.scene.control.ScrollPane(floorCanvas);
        canvasScroll.setPannable(true);
        canvasScroll.getStyleClass().add("overview-scroll");
        var mapCard = new VBox(8, new VBox(2, mapTitle, mapSub), canvasScroll);
        mapCard.getStyleClass().add("card");

        pickStopsTable.getColumns().add(UiFormat.numberColumn("#", 40, s -> String.valueOf(s.step())));
        pickStopsTable.getColumns().add(UiFormat.monoColumn("Bin", 76, PickStop::binLocation));
        pickStopsTable.getColumns().add(UiFormat.monoColumn("SKU", 70, PickStop::productId));
        pickStopsTable.getColumns().add(UiFormat.textColumn("Product", 130, PickStop::productName));
        pickStopsTable.getColumns().add(UiFormat.numberColumn("Qty", 52, s -> String.valueOf(s.quantity())));
        pickStopsTable.getColumns().add(UiFormat.numberColumn("Leg (m)", 68, s -> String.format("%.1f", s.legMeters())));
        pickStopsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        pickStopsTable.setPlaceholder(new Label("No pick sequence computed"));

        var stopsTitle = new Label("Pick sequence");
        stopsTitle.getStyleClass().add("section-title");
        var stopsCard = new VBox(8, stopsTitle, pickStopsTable);
        stopsCard.getStyleClass().add("card");
        VBox.setVgrow(pickStopsTable, Priority.ALWAYS);
        HBox.setHgrow(stopsCard, Priority.ALWAYS);

        var body = new ResponsiveSplitPane(mapCard, stopsCard, 360);
        VBox.setVgrow(body, Priority.ALWAYS);

        var wrap = new VBox(12, controls, body);
        wrap.setPadding(new Insets(12, 0, 0, 0));
        VBox.setVgrow(wrap, Priority.ALWAYS);
        return new Tab("Floor pick-route optimizer (2-opt TSP)", wrap);
    }

    private Tab buildAutoPilotTab() {
        autoPoCheck.setSelected(true);
        quarantineExpiredCheck.setSelected(false);
        runAutoPilotButton.getStyleClass().add("btn-accent");
        autoPilotSummaryLabel.getStyleClass().add("mono-tag");

        var controls = ResponsiveLayout.responsiveToolbar(
                autoPoCheck, quarantineExpiredCheck, runAutoPilotButton);

        autoPilotLogList.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px;");
        VBox.setVgrow(autoPilotLogList, Priority.ALWAYS);

        var title = new Label("Autonomous Operations Decision Log");
        title.getStyleClass().add("section-title");
        var sub = new Label("Evaluates FEFO expiry quarantine rules and uncovered low-stock EOQ triggers atomically");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        var card = new VBox(10, new VBox(2, title, sub), controls, autoPilotSummaryLabel, autoPilotLogList);
        card.getStyleClass().add("card");
        VBox.setVgrow(card, Priority.ALWAYS);

        var wrap = new VBox(card);
        wrap.setPadding(new Insets(12, 0, 0, 0));
        VBox.setVgrow(card, Priority.ALWAYS);
        return new Tab("Autonomous Auto-Pilot", wrap);
    }

    private VBox metricCard(String title, Label value) {
        var lbl = new Label(title);
        lbl.getStyleClass().add("kpi-label");
        value.getStyleClass().add("section-title");
        var box = new VBox(2, lbl, value);
        box.setPadding(new Insets(10, 12, 10, 12));
        box.setStyle("-fx-background-color: #f8fafc; -fx-border-color: #e2e8ea; -fx-border-radius: 8; -fx-background-radius: 8;");
        return box;
    }

    private void drawFloorPlan(PickRouteResult result, List<Product> allProducts) {
        GraphicsContext g = floorCanvas.getGraphicsContext2D();
        double w = floorCanvas.getWidth();
        double h = floorCanvas.getHeight();

        g.setFill(Color.web("#fafbfc"));
        g.fillRect(0, 0, w, h);
        g.setStroke(Color.web("#e2e8ea"));
        g.setLineWidth(1);
        g.strokeRect(0.5, 0.5, w - 1, h - 1);

        double padL = 56;
        double padT = 36;
        double scaleX = 25.0; // meters -> px
        double scaleY = 17.0;

        // Draw aisle lanes A..D
        g.setFont(Font.font("JetBrains Mono", 11));
        for (int aisle = 1; aisle <= 4; aisle++) {
            double ax = padL + aisle * 4.5 * scaleX;
            g.setFill(Color.web("#f1f5f9"));
            g.fillRoundRect(ax - 22, padT, 44, 18.0 * scaleY, 6, 6);
            g.setStroke(Color.web("#e2e8ea"));
            g.strokeRoundRect(ax - 22, padT, 44, 18.0 * scaleY, 6, 6);
            g.setFill(Color.web("#475569"));
            g.fillText("Aisle " + (char) ('A' + aisle - 1), ax - 20, padT - 10);
        }

        // Draw all warehouse bins quietly
        for (var p : allProducts) {
            BinCoord c = model.WarehouseAlgorithms.parseBinCoord(p.binLocation());
            double px = padL + c.xMeters() * scaleX;
            double py = padT + c.yMeters() * scaleY;
            g.setFill(Color.web("#cbd5e1"));
            g.fillOval(px - 3, py - 3, 6, 6);
        }

        // Loading dock at (0,0)
        double dockX = padL;
        double dockY = padT;
        g.setFill(Color.web("#0f172a"));
        g.fillRoundRect(dockX - 18, dockY - 12, 36, 24, 6, 6);
        g.setFill(Color.WHITE);
        g.fillText("DOCK", dockX - 14, dockY + 4);

        // Draw optimized aisle-metric route
        var stops = result.stops();
        if (!stops.isEmpty()) {
            g.setStroke(Color.web("#047857"));
            g.setLineWidth(2.2);

            double curX = dockX;
            double curY = dockY;
            for (var s : stops) {
                double nx = padL + s.coord().xMeters() * scaleX;
                double ny = padT + s.coord().yMeters() * scaleY;
                drawOrthogonalWalk(g, curX, curY, nx, ny, padT, padT + 18.0 * scaleY);
                curX = nx;
                curY = ny;
            }
            drawOrthogonalWalk(g, curX, curY, dockX, dockY, padT, padT + 18.0 * scaleY);

            for (var s : stops) {
                double sx = padL + s.coord().xMeters() * scaleX;
                double sy = padT + s.coord().yMeters() * scaleY;
                g.setFill(Color.web("#047857"));
                g.fillOval(sx - 10, sy - 10, 20, 20);
                g.setFill(Color.WHITE);
                g.fillText(String.valueOf(s.step()), sx - 3.5, sy + 4);
                g.setFill(Color.web("#0f172a"));
                g.fillText(s.binLocation(), sx + 13, sy + 4);
            }
        }
    }

    private void drawOrthogonalWalk(
            GraphicsContext g,
            double x1, double y1,
            double x2, double y2,
            double frontY, double backY
    ) {
        if (Math.abs(x1 - x2) < 1.0) {
            g.strokeLine(x1, y1, x2, y2);
            return;
        }
        double viaFront = Math.abs(y1 - frontY) + Math.abs(x2 - x1) + Math.abs(y2 - frontY);
        double viaBack = Math.abs(backY - y1) + Math.abs(x2 - x1) + Math.abs(backY - y2);
        double corridorY = (viaFront <= viaBack) ? frontY : backY;
        g.strokeLine(x1, y1, x1, corridorY);
        g.strokeLine(x1, corridorY, x2, corridorY);
        g.strokeLine(x2, corridorY, x2, y2);
    }
}
