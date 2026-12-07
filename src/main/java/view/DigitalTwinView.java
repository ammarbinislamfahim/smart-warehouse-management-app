package view;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import javafx.animation.AnimationTimer;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.AmbientLight;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SceneAntialiasing;
import javafx.scene.SubScene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Box;
import javafx.scene.shape.Sphere;
import javafx.scene.text.Font;
import javafx.scene.text.Text;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;
import model.Order;
import model.Order.OrderStatus;
import model.Product;
import model.WarehouseAlgorithms;
import model.WarehouseAlgorithms.PickStop;
import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Interactive Hardware-Accelerated JavaFX 3D Warehouse Digital Twin:
 * - Drag to 3D orbit, right-drag to pan, scroll to zoom, click any 3D rack bin
 * - Live AGV 3D picker robot simulation along 2-opt optimal paths
 * - Direct floor actions: Restock +10, Write off expired batch, Fulfill order
 */
public class DigitalTwinView {
    public enum HeatmapMode {
        STOCK_DENSITY("Stock density"),
        EXPIRY_RISK("Expiry risk"),
        PICK_HEAT("Pick priority");

        private final String label;

        HeatmapMode(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private static final double DOCK_X = -250.0;
    private static final double DOCK_Z = 40.0;

    private final ResponsiveSplitPane root;
    private final StackPane viewport3dHolder = new StackPane();
    private SubScene subScene;
    private Box floorBox;
    private final List<Box> laneBoxes = new ArrayList<>();
    private final List<Text> floorLabels = new ArrayList<>();

    // 3D Scene graph
    private final Group worldRoot = new Group();
    private final Group racksGroup = new Group();
    private final Group routeGroup = new Group();
    private final Group agvGroup = new Group();
    private final Group agvCargoGroup = new Group();

    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final Rotate yawRotate = new Rotate(-36, Rotate.Y_AXIS);
    private final Rotate pitchRotate = new Rotate(-28, Rotate.X_AXIS);
    private final Translate panTranslate = new Translate(0, 0, 0);
    private final Translate zoomTranslate = new Translate(0, 0, -920);

    private double lastMouseX;
    private double lastMouseY;

    public final ComboBox<HeatmapMode> heatmapBox = new ComboBox<>();
    public final ComboBox<Order> orderSimBox = new ComboBox<>();
    public final Button simulateAgvButton = new Button("Simulate AGV pick");
    public final Button stopAgvButton = new Button("Reset dock");
    private final Button camIsoBtn = new Button("3D Orbit");
    private final Button camTopBtn = new Button("Top-Down");
    private final Button camAisleBtn = new Button("Aisle View");

    private final Label selectedBinTag = new Label("Click any 3D rack in space");
    private final Label selectedSkuLabel = new Label("No rack selected");
    private final Label selectedDetailsLabel = new Label("Drag left mouse to orbit 360°, scroll to zoom, right-drag to pan, or click a 3D pallet to inspect and act on it.");
    public final Button quickRestockButton = new Button("Quick restock +10");
    public final Button writeOffButton = new Button("Write off expired");

    private final Label agvStatusLabel = new Label("AGV-01 Idle at Loading Dock");
    private final Label agvTelemetryLabel = new Label("Distance: 0.0 m · Est. time: 0s · Payload: 0 stops");
    public final Button fulfillOrderButton = new Button("Fulfill simulated order");

    private List<Product> products = List.of();
    private final Map<String, Product> binToProduct = new HashMap<>();
    private Product inspectedProduct;

    private Consumer<Product> onQuickRestock;
    private Consumer<Product> onWriteOffExpired;
    private Consumer<Order> onFulfillOrder;

    // 3D AGV Animation state
    private final List<double[]> waypoints = new ArrayList<>();
    private final List<PickStop> activeStops = new ArrayList<>();
    private int currentWaypoint = 0;
    private double agvX = DOCK_X;
    private double agvZ = DOCK_Z;
    private int carriedParcels = 0;
    private double traveledMeters = 0.0;
    private boolean agvRunning = false;
    private long lastFrameNanos = 0L;

    private final AnimationTimer timer = new AnimationTimer() {
        @Override
        public void handle(long now) {
            if (lastFrameNanos == 0L) {
                lastFrameNanos = now;
                return;
            }
            double dt = Math.min(0.05, (now - lastFrameNanos) / 1_000_000_000.0);
            lastFrameNanos = now;
            if (agvRunning) {
                stepAgv(dt);
            }
        }
    };

    public DigitalTwinView() {
        build3dWorld();
        root = new ResponsiveSplitPane(buildCanvasCard(), buildInspectorCard(), 325);
        timer.start();
    }

    public Node getRoot() {
        return root;
    }

    public void setDarkMode(boolean dark) {
        if (subScene != null) {
            subScene.setFill(Color.web(dark ? "#0b0f17" : "#f1f5f9"));
        }
        if (floorBox != null) {
            floorBox.setMaterial(new PhongMaterial(Color.web(dark ? "#161f30" : "#e2e8ea")));
        }
        for (var lane : laneBoxes) {
            lane.setMaterial(new PhongMaterial(Color.web(dark ? "#1e293b" : "#cbd5e1")));
        }
        for (var lbl : floorLabels) {
            lbl.setFill(Color.web(dark ? "#94a3b8" : "#334155"));
        }
    }
    public void setOnQuickRestock(Consumer<Product> handler) {
        this.onQuickRestock = handler;
    }

    public void setOnWriteOffExpired(Consumer<Product> handler) {
        this.onWriteOffExpired = handler;
    }

    public void setOnFulfillOrder(Consumer<Order> handler) {
        this.onFulfillOrder = handler;
    }

    public void setData(List<Product> products, List<Order> orders) {
        this.products = products;
        binToProduct.clear();
        for (var p : products) {
            var coord = WarehouseAlgorithms.parseBinCoord(p.binLocation());
            String key = coord.aisleIndex() + ":" + Math.min(5, Math.max(1, coord.bayIndex()));
            binToProduct.putIfAbsent(key, p);
        }

        if (inspectedProduct != null) {
            inspectedProduct = products.stream()
                    .filter(p -> p.id().equals(inspectedProduct.id()))
                    .findFirst().orElse(null);
            updateInspectorPanel(inspectedProduct, inspectedProduct == null ? null : inspectedProduct.binLocation());
        }

        var prev = orderSimBox.getValue();
        orderSimBox.setItems(FXCollections.observableArrayList(orders));
        if (prev != null && orders.stream().anyMatch(o -> o.id().equals(prev.id()))) {
            orderSimBox.setValue(orders.stream().filter(o -> o.id().equals(prev.id())).findFirst().orElse(null));
        } else if (!orders.isEmpty()) {
            orderSimBox.setValue(orders.stream()
                    .filter(o -> o.status() == OrderStatus.PENDING)
                    .findFirst().orElse(orders.getFirst()));
        }
        rebuild3dRacks();
    }

    public void startOrderSimulation(Order order) {
        if (order == null || order.items().isEmpty()) {
            agvStatusLabel.setText("Select an order with line items to simulate");
            return;
        }
        Map<String, Product> map = new HashMap<>();
        for (var p : products) {
            map.put(p.id(), p);
        }
        var route = WarehouseAlgorithms.optimizePickRoute(order.items(), map);
        activeStops.clear();
        activeStops.addAll(route.stops());
        waypoints.clear();
        waypoints.add(new double[]{DOCK_X, DOCK_Z});

        double curX = DOCK_X;
        double curZ = DOCK_Z;
        for (var stop : route.stops()) {
            double[] pos = bayFloorXZ(stop.coord().aisleIndex(), Math.min(5, Math.max(1, stop.coord().bayIndex())));
            double aisleLaneX = pos[0] - 48.0; // drive along aisle lane next to rack
            addOrthogonalSegments(curX, curZ, aisleLaneX, pos[1]);
            curX = aisleLaneX;
            curZ = pos[1];
        }
        addOrthogonalSegments(curX, curZ, DOCK_X, DOCK_Z);

        agvX = DOCK_X;
        agvZ = DOCK_Z;
        currentWaypoint = 1;
        carriedParcels = 0;
        traveledMeters = 0.0;
        agvRunning = waypoints.size() > 1;
        updateAgvTransform();
        rebuildAgvCargo();
        rebuild3dRoute();
        rebuild3dRacks();
        agvStatusLabel.setText("AGV-01 dispatched for " + order.id() + " (" + route.stops().size() + " stops)");
    }

    public void resetAgv() {
        agvRunning = false;
        agvX = DOCK_X;
        agvZ = DOCK_Z;
        carriedParcels = 0;
        traveledMeters = 0.0;
        waypoints.clear();
        activeStops.clear();
        updateAgvTransform();
        rebuildAgvCargo();
        routeGroup.getChildren().clear();
        rebuild3dRacks();
        agvStatusLabel.setText("AGV-01 Idle at Loading Dock");
        agvTelemetryLabel.setText("Distance: 0.0 m · Est. time: 0s · Payload: 0 stops");
    }

    private void addOrthogonalSegments(double x1, double z1, double x2, double z2) {
        if (Math.abs(x1 - x2) < 2.0) {
            waypoints.add(new double[]{x2, z2});
            return;
        }
        double frontCorridorZ = -210.0;
        double backCorridorZ = 210.0;
        double viaFront = Math.abs(z1 - frontCorridorZ) + Math.abs(x2 - x1) + Math.abs(z2 - frontCorridorZ);
        double viaBack = Math.abs(z1 - backCorridorZ) + Math.abs(x2 - x1) + Math.abs(z2 - backCorridorZ);
        double corridorZ = (viaFront <= viaBack) ? frontCorridorZ : backCorridorZ;
        waypoints.add(new double[]{x1, corridorZ});
        waypoints.add(new double[]{x2, corridorZ});
        waypoints.add(new double[]{x2, z2});
    }

    private void stepAgv(double dt) {
        if (currentWaypoint >= waypoints.size()) {
            agvRunning = false;
            agvStatusLabel.setText("Mission verified · Returned to Loading Dock");
            return;
        }
        double[] target = waypoints.get(currentWaypoint);
        double dx = target[0] - agvX;
        double dz = target[1] - agvZ;
        double dist = Math.hypot(dx, dz);
        double speedPx = 155.0;
        double step = speedPx * dt;

        if (dist <= step) {
            agvX = target[0];
            agvZ = target[1];
            traveledMeters += dist * 0.08;
            currentWaypoint++;
            for (var s : activeStops) {
                double[] pos = bayFloorXZ(s.coord().aisleIndex(), Math.min(5, Math.max(1, s.coord().bayIndex())));
                if (Math.hypot(agvX - (pos[0] - 48.0), agvZ - pos[1]) < 15.0 && carriedParcels < s.step()) {
                    carriedParcels = s.step();
                    rebuildAgvCargo();
                    agvStatusLabel.setText("Picked stop " + s.step() + "/" + activeStops.size() + " · " + s.binLocation());
                }
            }
        } else {
            agvX += (dx / dist) * step;
            agvZ += (dz / dist) * step;
            traveledMeters += step * 0.08;
        }
        updateAgvTransform();
        int estSeconds = (int) Math.round(traveledMeters / 1.4);
        agvTelemetryLabel.setText(String.format("Distance: %.1f m · Walk time: %ds · Loaded: %d/%d",
                traveledMeters, estSeconds, carriedParcels, activeStops.size()));
    }

    // ---------- True 3D Scene Setup ----------

    private void build3dWorld() {
        camera.setNearClip(1.0);
        camera.setFarClip(5000.0);
        camera.setFieldOfView(40);
        camera.getTransforms().addAll(panTranslate, yawRotate, pitchRotate, zoomTranslate);

        // Floor slab
        floorBox = new Box(760, 8, 560);
        floorBox.setTranslateY(4);
        floorBox.setTranslateX(55);
        floorBox.setMaterial(new PhongMaterial(Color.web("#e2e8ea")));

        // Subtle aisle lane markings
        var lanesGroup = new Group();
        for (int aisle = 1; aisle <= 4; aisle++) {
            double ax = -120 + (aisle - 1) * 145;
            var lane = new Box(42, 1, 430);
            lane.setTranslateX(ax - 46);
            lane.setTranslateY(-0.5);
            lane.setMaterial(new PhongMaterial(Color.web("#cbd5e1")));
            laneBoxes.add(lane);
            lanesGroup.getChildren().add(lane);

            var label = new Text("AISLE " + (char) ('A' + aisle - 1));
            label.setFont(Font.font("JetBrains Mono", 14));
            label.setFill(Color.web("#334155"));
            label.setTranslateX(ax - 66);
            label.setTranslateY(-2);
            label.setTranslateZ(-228);
            label.getTransforms().add(new Rotate(-90, Rotate.X_AXIS));
            floorLabels.add(label);
            lanesGroup.getChildren().add(label);
        }

        // 3D Loading Dock apron
        var dock = new Box(96, 16, 110);
        dock.setTranslateX(DOCK_X);
        dock.setTranslateY(-8);
        dock.setTranslateZ(DOCK_Z);
        dock.setMaterial(new PhongMaterial(Color.web("#1e293b")));

        var dockStrip = new Box(98, 4, 14);
        dockStrip.setTranslateX(DOCK_X);
        dockStrip.setTranslateY(-17);
        dockStrip.setTranslateZ(DOCK_Z + 46);
        dockStrip.setMaterial(new PhongMaterial(Color.web("#047857")));

        var dockText = new Text("DOCK");
        dockText.setFont(Font.font("JetBrains Mono", 14));
        dockText.setFill(Color.web("#0f172a"));
        dockText.setTranslateX(DOCK_X - 18);
        dockText.setTranslateY(-2);
        dockText.setTranslateZ(DOCK_Z + 78);
        dockText.getTransforms().add(new Rotate(-90, Rotate.X_AXIS));

        // 3D AGV Picker Robot
        var chassis = new Box(36, 12, 44);
        chassis.setTranslateY(-8);
        chassis.setMaterial(new PhongMaterial(Color.web("#0f172a")));
        var bumper = new Box(40, 4, 48);
        bumper.setTranslateY(-4);
        bumper.setMaterial(new PhongMaterial(Color.web("#059669")));
        var beacon = new Sphere(5);
        beacon.setTranslateY(-18);
        beacon.setTranslateZ(-14);
        beacon.setMaterial(new PhongMaterial(Color.web("#f59e0b")));
        agvGroup.getChildren().addAll(chassis, bumper, beacon, agvCargoGroup);
        updateAgvTransform();

        // Lights
        var ambient = new AmbientLight(Color.rgb(175, 180, 188));
        var keyLight = new PointLight(Color.WHITE);
        keyLight.setTranslateX(-300);
        keyLight.setTranslateY(-520);
        keyLight.setTranslateZ(-380);
        var fillLight = new PointLight(Color.rgb(220, 232, 245));
        fillLight.setTranslateX(420);
        fillLight.setTranslateY(-380);
        fillLight.setTranslateZ(420);

        worldRoot.getChildren().addAll(
                floorBox, lanesGroup, dock, dockStrip, dockText,
                routeGroup, racksGroup, agvGroup,
                ambient, keyLight, fillLight
        );
    }

    private void rebuild3dRacks() {
        racksGroup.getChildren().clear();
        HeatmapMode mode = heatmapBox.getValue() == null ? HeatmapMode.STOCK_DENSITY : heatmapBox.getValue();

        PhongMaterial steelMat = new PhongMaterial(Color.web("#475569"));
        PhongMaterial shelfMat = new PhongMaterial(Color.web("#94a3b8"));

        for (int aisle = 1; aisle <= 4; aisle++) {
            for (int bay = 1; bay <= 5; bay++) {
                double[] xz = bayFloorXZ(aisle, bay);
                double bx = xz[0];
                double bz = xz[1];
                String key = aisle + ":" + bay;
                Product p = binToProduct.get(key);
                String binCode = (char) ('A' + aisle - 1) + "-0" + bay + "-01";

                // Steel rack shelf deck
                var deck = new Box(52, 4, 52);
                deck.setTranslateX(bx);
                deck.setTranslateY(-2);
                deck.setTranslateZ(bz);
                deck.setMaterial(shelfMat);

                // 4 corner steel uprights
                for (double ox : new double[]{-24, 24}) {
                    for (double oz : new double[]{-24, 24}) {
                        var post = new Box(3.5, 92, 3.5);
                        post.setTranslateX(bx + ox);
                        post.setTranslateY(-46);
                        post.setTranslateZ(bz + oz);
                        post.setMaterial(steelMat);
                        racksGroup.getChildren().add(post);
                    }
                }
                // Upper rack crossbeam shelf
                var topDeck = new Box(52, 3, 52);
                topDeck.setTranslateX(bx);
                topDeck.setTranslateY(-90);
                topDeck.setTranslateZ(bz);
                topDeck.setMaterial(shelfMat);
                racksGroup.getChildren().addAll(deck, topDeck);

                // 3D Cargo block representing real SKU stock
                double cargoH = (p == null) ? 14.0 : Math.min(82.0, 18.0 + (p.quantity() / 220.0) * 64.0);
                var cargo = new Box(40, cargoH, 40);
                cargo.setTranslateX(bx);
                cargo.setTranslateY(-4 - cargoH / 2.0);
                cargo.setTranslateZ(bz);

                boolean selected = p != null && inspectedProduct != null && p.id().equals(inspectedProduct.id());
                Color baseColor = selected ? Color.web("#0284c7") : rackColor(p, mode);
                var mat = new PhongMaterial(baseColor);
                mat.setSpecularColor(Color.rgb(255, 255, 255, 0.35));
                cargo.setMaterial(mat);

                cargo.setOnMouseClicked(e -> {
                    if (e.getButton() == MouseButton.PRIMARY) {
                        inspectedProduct = p;
                        updateInspectorPanel(p, binCode);
                        rebuild3dRacks();
                        e.consume();
                    }
                });
                racksGroup.getChildren().add(cargo);

                if (p != null) {
                    var skuText = new Text(p.id());
                    skuText.setFont(Font.font("JetBrains Mono", 10.5));
                    skuText.setFill(Color.web("#0f172a"));
                    skuText.setTranslateX(bx - 13);
                    skuText.setTranslateY(-96);
                    skuText.setTranslateZ(bz);
                    racksGroup.getChildren().add(skuText);
                }
            }
        }
    }

    private void rebuild3dRoute() {
        routeGroup.getChildren().clear();
        if (waypoints.size() < 2) {
            return;
        }
        PhongMaterial routeMat = new PhongMaterial(Color.web("#059669"));
        for (int i = 0; i < waypoints.size() - 1; i++) {
            double x1 = waypoints.get(i)[0];
            double z1 = waypoints.get(i)[1];
            double x2 = waypoints.get(i + 1)[0];
            double z2 = waypoints.get(i + 1)[1];
            double len = Math.hypot(x2 - x1, z2 - z1);
            if (len < 1.0) {
                continue;
            }
            var seg = new Box(Math.max(5.0, Math.abs(x2 - x1) + 5.0), 2.0, Math.max(5.0, Math.abs(z2 - z1) + 5.0));
            seg.setTranslateX((x1 + x2) / 2.0);
            seg.setTranslateY(-1.2);
            seg.setTranslateZ((z1 + z2) / 2.0);
            seg.setMaterial(routeMat);
            routeGroup.getChildren().add(seg);
        }
    }

    private void rebuildAgvCargo() {
        agvCargoGroup.getChildren().clear();
        for (int i = 0; i < carriedParcels; i++) {
            var parcel = new Box(22, 10, 22);
            parcel.setTranslateY(-19 - i * 11);
            parcel.setTranslateZ(6);
            parcel.setMaterial(new PhongMaterial(Color.web("#d97706")));
            agvCargoGroup.getChildren().add(parcel);
        }
    }

    private void updateAgvTransform() {
        agvGroup.setTranslateX(agvX);
        agvGroup.setTranslateZ(agvZ);
    }

    private double[] bayFloorXZ(int aisle, int bay) {
        double x = -120.0 + (aisle - 1) * 145.0;
        double z = -155.0 + (bay - 1) * 78.0;
        return new double[]{x, z};
    }

    private Color rackColor(Product p, HeatmapMode mode) {
        if (p == null) {
            return Color.web("#cbd5e1");
        }
        return switch (mode) {
            case STOCK_DENSITY -> {
                if (p.isOutOfStock()) yield Color.web("#dc2626");
                if (p.isLowStock()) yield Color.web("#d97706");
                yield Color.web("#059669");
            }
            case EXPIRY_RISK -> {
                if (p.isExpired()) yield Color.web("#dc2626");
                if (p.isExpiringSoon()) yield Color.web("#d97706");
                yield Color.web("#94a3b8");
            }
            case PICK_HEAT -> {
                boolean inActive = activeStops.stream().anyMatch(s -> s.productId().equals(p.id()));
                yield inActive ? Color.web("#059669") : Color.web("#cbd5e1");
            }
        };
    }

    private void setCameraPreset(double yaw, double pitch, double zoomZ) {
        panTranslate.setX(0);
        panTranslate.setY(0);
        panTranslate.setZ(0);
        yawRotate.setAngle(yaw);
        pitchRotate.setAngle(pitch);
        zoomTranslate.setZ(zoomZ);
    }

    // ---------- UI Panels ----------

    private VBox buildCanvasCard() {
        heatmapBox.setItems(FXCollections.observableArrayList(HeatmapMode.values()));
        heatmapBox.setValue(HeatmapMode.STOCK_DENSITY);
        heatmapBox.setOnAction(e -> rebuild3dRacks());

        orderSimBox.setPrefWidth(210);
        orderSimBox.setMaxWidth(230);
        simulateAgvButton.getStyleClass().add("btn-accent");
        stopAgvButton.getStyleClass().add("btn-ghost");
        simulateAgvButton.setOnAction(e -> startOrderSimulation(orderSimBox.getValue()));
        stopAgvButton.setOnAction(e -> resetAgv());

        camIsoBtn.getStyleClass().add("btn-inline");
        camTopBtn.getStyleClass().add("btn-inline");
        camAisleBtn.getStyleClass().add("btn-inline");
        camIsoBtn.setOnAction(e -> setCameraPreset(-36, -28, -920));
        camTopBtn.setOnAction(e -> setCameraPreset(0, -86, -980));
        camAisleBtn.setOnAction(e -> setCameraPreset(-12, -12, -680));

        var toolbar = ResponsiveLayout.responsiveToolbar(
                UiFormat.fieldLabel("Heatmap"), heatmapBox,
                UiFormat.fieldLabel("Order"), orderSimBox,
                simulateAgvButton, stopAgvButton,
                camIsoBtn, camTopBtn, camAisleBtn
        );

        subScene = new SubScene(worldRoot, 680, 440, true, SceneAntialiasing.BALANCED);
        subScene.setFill(Color.web("#f1f5f9"));
        subScene.setCamera(camera);

        viewport3dHolder.getChildren().add(subScene);
        viewport3dHolder.setMinWidth(0);
        viewport3dHolder.setMinHeight(360);
        viewport3dHolder.setPrefHeight(480);
        VBox.setVgrow(viewport3dHolder, Priority.ALWAYS);

        subScene.widthProperty().bind(viewport3dHolder.widthProperty());
        subScene.heightProperty().bind(viewport3dHolder.heightProperty());

        subScene.setOnMousePressed(e -> {
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();
        });
        subScene.setOnMouseDragged(e -> {
            double dx = e.getSceneX() - lastMouseX;
            double dy = e.getSceneY() - lastMouseY;
            lastMouseX = e.getSceneX();
            lastMouseY = e.getSceneY();

            if (e.isSecondaryButtonDown() || e.isShiftDown()) {
                panTranslate.setX(Math.max(-350, Math.min(350, panTranslate.getX() - dx * 0.8)));
                panTranslate.setZ(Math.max(-350, Math.min(350, panTranslate.getZ() + dy * 0.8)));
            } else if (e.isPrimaryButtonDown()) {
                yawRotate.setAngle(yawRotate.getAngle() + dx * 0.45);
                double nextPitch = pitchRotate.getAngle() - dy * 0.40;
                pitchRotate.setAngle(Math.max(-88, Math.min(-6, nextPitch)));
            }
        });
        subScene.setOnScroll(e -> {
            double nextZ = zoomTranslate.getZ() + e.getDeltaY() * 1.4;
            zoomTranslate.setZ(Math.max(-1800, Math.min(-340, nextZ)));
        });

        var legend = new Label("Left-drag: 3D orbit · Right-drag: pan · Scroll: zoom · Click any 3D rack pallet to inspect & restock/write off");
        legend.getStyleClass().add("section-subtitle");
        legend.setWrapText(true);

        var card = new VBox(10, toolbar, viewport3dHolder, legend);
        card.getStyleClass().add("card");
        return card;
    }

    private VBox buildInspectorCard() {
        var title = new Label("3D Digital Twin Control");
        title.getStyleClass().add("section-title");
        var purpose = new Label("Live virtual replica of the physical floor: spot expiry & stock risks visually, simulate pick missions before dispatching workers, and trigger instant floor actions.");
        purpose.getStyleClass().add("section-subtitle");
        purpose.setWrapText(true);

        selectedBinTag.getStyleClass().add("mono-tag");
        selectedSkuLabel.getStyleClass().add("section-title");
        selectedDetailsLabel.getStyleClass().add("section-subtitle");
        selectedDetailsLabel.setWrapText(true);

        quickRestockButton.getStyleClass().add("btn-accent");
        writeOffButton.getStyleClass().add("btn-danger");
        quickRestockButton.setDisable(true);
        writeOffButton.setDisable(true);
        quickRestockButton.setMaxWidth(Double.MAX_VALUE);
        writeOffButton.setMaxWidth(Double.MAX_VALUE);
        quickRestockButton.setOnAction(e -> {
            if (inspectedProduct != null && onQuickRestock != null) {
                onQuickRestock.accept(inspectedProduct);
            }
        });
        writeOffButton.setOnAction(e -> {
            if (inspectedProduct != null && onWriteOffExpired != null) {
                onWriteOffExpired.accept(inspectedProduct);
            }
        });
        var binActions = new HBox(8, quickRestockButton, writeOffButton);
        HBox.setHgrow(quickRestockButton, Priority.ALWAYS);
        HBox.setHgrow(writeOffButton, Priority.ALWAYS);

        var agvTitle = new Label("Pick Mission Simulator & Dispatch");
        agvTitle.getStyleClass().add("section-title");
        agvStatusLabel.getStyleClass().add("field-label");
        agvStatusLabel.setWrapText(true);
        agvTelemetryLabel.getStyleClass().add("mono-tag");
        agvTelemetryLabel.setWrapText(true);

        fulfillOrderButton.getStyleClass().add("btn-primary");
        fulfillOrderButton.setMaxWidth(Double.MAX_VALUE);
        fulfillOrderButton.setOnAction(e -> {
            var order = orderSimBox.getValue();
            if (order != null && onFulfillOrder != null) {
                onFulfillOrder.accept(order);
            }
        });

        var card = new VBox(10,
                new VBox(2, title, purpose),
                new Separator(),
                selectedBinTag,
                selectedSkuLabel,
                selectedDetailsLabel,
                binActions,
                new Separator(),
                agvTitle,
                agvStatusLabel,
                agvTelemetryLabel,
                fulfillOrderButton
        );
        card.getStyleClass().add("card");
        return card;
    }

    private void updateInspectorPanel(Product p, String binCode) {
        if (p == null) {
            selectedBinTag.setText(binCode == null ? "Click any 3D rack in space" : "BIN " + binCode);
            selectedSkuLabel.setText(binCode == null ? "No rack selected" : "Empty rack slot");
            selectedDetailsLabel.setText("No active SKU is currently assigned to this storage bay.");
            quickRestockButton.setDisable(true);
            writeOffButton.setDisable(true);
            return;
        }
        selectedBinTag.setText("BIN " + p.binLocation() + " · " + p.id());
        selectedSkuLabel.setText(p.name());
        selectedDetailsLabel.setText(String.format(
                "Category: %s%nOn hand: %d %s (Reorder: %d)%nUnit price: %s · Value: %s%nExpiry: %s (%s)",
                p.category(),
                p.quantity(), p.unit(), p.reorderLevel(),
                UiFormat.money(p.price()), UiFormat.money(p.stockValue()),
                p.expiryDate(), p.status()
        ));
        quickRestockButton.setDisable(false);
        writeOffButton.setDisable(!(p.isExpired() && p.quantity() > 0));
    }
}
