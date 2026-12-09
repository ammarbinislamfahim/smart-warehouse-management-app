package controller;

import java.math.BigDecimal;

import javafx.stage.Stage;
import javafx.stage.Window;
import model.AuthService;
import model.Database;
import model.DesktopSession;
import model.Order.OrderStatus;
import model.OrderModel;
import model.ProductModel;
import model.StockMovement.MovementType;
import model.StockMovementModel;
import model.SupplierModel;
import model.WarehouseAlgorithms;
import model.WarehouseModel;
import model.WarehouseSimulation.CopilotResponse;
import view.AppShellView;
import view.AppShellView.NavSection;
import view.CopilotDialog;
import view.DigitalTwinView;
import view.ForecastView;
import view.IntelligenceView;
import view.InventoryView;
import view.MovementsView;
import view.OrdersView;
import view.OverviewView;
import view.SecurityApiView;
import view.SuppliersView;
import view.WarehousesView;

/**
 * Top-level JavaFX App Shell coordinator connecting responsive navigation,
 * Copilot NLP command execution, 3D Digital Twin, Forecast Lab, Security/API, and CRUD workspaces.
 */
public class AppFxController {
    private final Database db;
    private final AuthService auth;
    private final Runnable onSignOut;
    private final ProductModel productModel;
    private final SupplierModel supplierModel;
    private final WarehouseModel warehouseModel;
    private final StockMovementModel movementModel;
    private final OrderModel orderModel;

    private final AppShellView shell;
    private final OverviewView overviewView = new OverviewView();
    private final DigitalTwinView digitalTwinView = new DigitalTwinView();
    private final ForecastView forecastView = new ForecastView();
    private final InventoryView inventoryView = new InventoryView();
    private final OrdersView ordersView = new OrdersView();
    private final MovementsView movementsView = new MovementsView();
    private final IntelligenceView intelligenceView = new IntelligenceView();
    private final SecurityApiView securityApiView = new SecurityApiView();
    private final SuppliersView suppliersView = new SuppliersView();
    private final WarehousesView warehousesView = new WarehousesView();

    private final InventoryController inventoryController;
    private final OrdersController ordersController;
    private final MovementsController movementsController;
    private final IntelligenceController intelligenceController;
    private final ForecastController forecastController;
    private final SecurityApiController securityApiController;
    private final SuppliersController suppliersController;
    private final WarehousesController warehousesController;

    private NavSection currentSection = NavSection.OVERVIEW;
    private int viewportStep = 0;

    public AppFxController(AppShellView shell, Database db, AuthService auth, Runnable onSignOut) {
        this.shell = shell;
        this.db = db;
        this.auth = auth;
        this.onSignOut = onSignOut;
        this.productModel = new ProductModel(db);
        this.supplierModel = new SupplierModel(db);
        this.warehouseModel = new WarehouseModel(db);
        this.movementModel = new StockMovementModel(db);
        this.orderModel = new OrderModel(db);

        this.inventoryController = new InventoryController(
                productModel, supplierModel, warehouseModel, movementModel,
                inventoryView, shell::showStatus, this::reloadAll);
        this.ordersController = new OrdersController(
                orderModel, productModel, supplierModel, warehouseModel, movementModel,
                ordersView, shell::showStatus, this::reloadAll);
        this.movementsController = new MovementsController(
                movementModel, productModel,
                movementsView, shell::showStatus, this::reloadAll);
        this.intelligenceController = new IntelligenceController(
                productModel, movementModel, orderModel, supplierModel,
                intelligenceView, shell::showStatus, this::reloadAll);
        this.forecastController = new ForecastController(
                productModel, movementModel, supplierModel, forecastView);
        this.securityApiController = new SecurityApiController(
                db, productModel, orderModel, movementModel, supplierModel, warehouseModel,
                securityApiView, shell::showStatus, this::reloadAll);
        this.suppliersController = new SuppliersController(
                supplierModel, suppliersView, shell::showStatus, this::reloadAll);
        this.warehousesController = new WarehousesController(
                warehouseModel, productModel, warehousesView, shell::showStatus, this::reloadAll);

        wireShell();
        onUserChanged();
        navigate(NavSection.OVERVIEW);
        reloadAll();
    }

    /** Called after a sign-in so every screen shows the new operator's name. */
    public void onUserChanged() {
        var user = DesktopSession.user();
        if (user == null) {
            return;
        }
        shell.setSignedInUser(user.displayName(), user.role().name());
        movementsController.applySignedInUser();
        shell.showStatus("Signed in as " + user.displayName() + " (" + user.role() + ")", false);
    }

    private void wireShell() {
        for (var section : NavSection.values()) {
            shell.navButton(section).setOnAction(e -> navigate(section));
        }

        shell.refreshButton.setOnAction(e -> reloadAll());
        shell.signOutButton.setOnAction(e -> onSignOut.run());
        shell.primaryActionButton.setOnAction(e -> handleContextualPrimaryAction());
        shell.copilotButton.setOnAction(e -> openCopilot());
        shell.viewportCycleButton.setOnAction(e -> cycleViewportPreset());
        shell.setOnThemeChanged(dark -> {
            overviewView.setDarkMode(dark);
            digitalTwinView.setDarkMode(dark);
            forecastView.setDarkMode(dark);
        });

        overviewView.setOnInspectProduct(product -> {
            navigate(NavSection.INVENTORY);
            inventoryController.focusProduct(product.id());
        });

        digitalTwinView.setOnQuickRestock(product -> {
            try {
                var saved = movementModel.recordMovement(
                        product.id(), MovementType.RECEIPT, 10,
                        "3D-TWIN-RESTOCK", "Quick restock from 3D Digital Twin", DesktopSession.operatorName());
                reloadAll();
                shell.showStatus("Restocked +10 units of " + product.id() + " (now " + saved.quantityAfter() + ")", false);
            } catch (RuntimeException ex) {
                shell.showStatus(ex.getMessage(), true);
            }
        });

        digitalTwinView.setOnWriteOffExpired(product -> {
            try {
                var saved = movementModel.recordMovement(
                        product.id(), MovementType.EXPIRED_WRITEOFF, product.quantity(),
                        "3D-TWIN-WRITEOFF", "Expired batch quarantined from 3D Digital Twin", DesktopSession.operatorName());
                reloadAll();
                shell.showStatus("Wrote off " + (-saved.quantityDelta()) + " expired units of " + product.id(), false);
            } catch (RuntimeException ex) {
                shell.showStatus(ex.getMessage(), true);
            }
        });

        digitalTwinView.setOnFulfillOrder(order -> {
            try {
                orderModel.fulfillOrder(order.id(), "3D-Digital-Twin");
                reloadAll();
                shell.showStatus("Fulfilled order " + order.id() + " from 3D Digital Twin", false);
            } catch (RuntimeException ex) {
                shell.showStatus(ex.getMessage(), true);
            }
        });
    }

    public void openCopilot() {
        Window owner = shell.getRoot().getScene() == null ? null : shell.getRoot().getScene().getWindow();
        new CopilotDialog(
                owner,
                productModel.getAll(),
                warehouseModel.getAll(),
                orderModel.getAll(),
                this::executeCopilot
        ).show();
    }

    private void executeCopilot(CopilotResponse res) {
        switch (res.intent()) {
            case NAVIGATE -> {
                if (res.targetSection() != null) {
                    navigate(NavSection.valueOf(res.targetSection()));
                }
            }
            case QUERY_PRODUCTS -> {
                navigate(NavSection.INVENTORY);
                if (res.productId() != null) {
                    inventoryController.focusProduct(res.productId());
                }
                shell.showStatus(res.headline(), false);
            }
            case STOCK_MOVE -> {
                if (res.productId() != null && res.movementType() != null && res.quantity() != null) {
                    try {
                        var saved = movementModel.recordMovement(
                                res.productId(), res.movementType(), res.quantity(),
                                "COPILOT", "Executed via NL Copilot", "Copilot");
                        reloadAll();
                        navigate(NavSection.INVENTORY);
                        inventoryController.focusProduct(res.productId());
                        shell.showStatus("Copilot applied " + saved.formattedDelta() + " to " + res.productId(), false);
                    } catch (RuntimeException e) {
                        shell.showStatus(e.getMessage(), true);
                    }
                }
            }
            case DP_RESTOCK -> {
                navigate(NavSection.INTELLIGENCE);
                if (res.budget() != null) {
                    intelligenceView.budgetField.setText(res.budget().toPlainString());
                    intelligenceController.runDpOptimizer();
                    shell.showStatus("DP optimizer ran for budget Tk " + res.budget(), false);
                }
            }
            case PICK_ROUTE -> {
                navigate(NavSection.DIGITAL_TWIN);
                if (res.orderId() != null) {
                    orderModel.find(res.orderId()).ifPresent(o -> {
                        digitalTwinView.orderSimBox.setValue(o);
                        digitalTwinView.startOrderSimulation(o);
                    });
                }
            }
            case VERIFY_INTEGRITY -> {
                navigate(NavSection.LEDGER);
                var report = movementModel.verifyLedgerIntegrity();
                shell.showStatus(report.detail(), !report.valid());
            }
            case OPEN_SCANNER -> {
                navigate(NavSection.SECURITY_API);
                securityApiController.openScannerWindow();
            }
            case HELP -> shell.showStatus(res.detail(), false);
        }
    }

    private void cycleViewportPreset() {
        Window w = shell.getRoot().getScene() == null ? null : shell.getRoot().getScene().getWindow();
        if (!(w instanceof Stage stage)) {
            return;
        }
        viewportStep = (viewportStep + 1) % 3;
        switch (viewportStep) {
            case 0 -> {
                stage.setWidth(1380);
                stage.setHeight(860);
                shell.setViewportLabel("Desktop");
            }
            case 1 -> {
                stage.setWidth(840);
                stage.setHeight(760);
                shell.setViewportLabel("Tablet");
            }
            default -> {
                stage.setWidth(412);
                stage.setHeight(780);
                shell.setViewportLabel("Phone");
            }
        }
        stage.centerOnScreen();
    }

    private void navigate(NavSection section) {
        this.currentSection = section;
        shell.setActiveSection(section);

        switch (section) {
            case OVERVIEW -> {
                shell.setContent(overviewView.getRoot());
                shell.primaryActionButton.setText("Add product");
            }
            case DIGITAL_TWIN -> {
                shell.setContent(digitalTwinView.getRoot());
                shell.primaryActionButton.setText("Simulate AGV");
            }
            case FORECAST -> {
                shell.setContent(forecastView.getRoot());
                shell.primaryActionButton.setText("Run stress");
            }
            case INVENTORY -> {
                shell.setContent(inventoryView.getRoot());
                shell.primaryActionButton.setText("New SKU");
            }
            case ORDERS -> {
                shell.setContent(ordersView.getRoot());
                shell.primaryActionButton.setText("New order");
            }
            case LEDGER -> {
                shell.setContent(movementsView.getRoot());
                shell.primaryActionButton.setText("Record move");
            }
            case INTELLIGENCE -> {
                shell.setContent(intelligenceView.getRoot());
                shell.primaryActionButton.setText("Run DP");
            }
            case SECURITY_API -> {
                shell.setContent(securityApiView.getRoot());
                shell.primaryActionButton.setText("Open scanner");
            }
            case SUPPLIERS -> {
                shell.setContent(suppliersView.getRoot());
                shell.primaryActionButton.setText("New supplier");
            }
            case WAREHOUSES -> {
                shell.setContent(warehousesView.getRoot());
                shell.primaryActionButton.setText("New warehouse");
            }
        }
    }

    private void handleContextualPrimaryAction() {
        switch (currentSection) {
            case OVERVIEW -> {
                navigate(NavSection.INVENTORY);
                inventoryController.startNewProduct();
            }
            case DIGITAL_TWIN -> digitalTwinView.startOrderSimulation(digitalTwinView.orderSimBox.getValue());
            case FORECAST -> forecastController.reload();
            case INVENTORY -> inventoryController.startNewProduct();
            case ORDERS -> ordersController.startNewOrder();
            case LEDGER -> movementsController.focusForm();
            case INTELLIGENCE -> intelligenceController.runDpOptimizer();
            case SECURITY_API -> securityApiController.openScannerWindow();
            case SUPPLIERS -> suppliersController.startNewSupplier();
            case WAREHOUSES -> warehousesController.startNewWarehouse();
        }
    }

    public void reloadAll() {
        boolean connected = db.isConnected();
        shell.setDbStatus(connected, connected ? "System online" : "System offline");
        if (!connected) {
            shell.showStatus("Storage unavailable. Click Refresh to retry.", true);
            return;
        }
        try {
            var products = productModel.getAll();
            var allMovements = movementModel.getAllChronological();
            var recent = movementModel.getRecent(8);
            var warehouses = warehouseModel.getAll();
            var warehouseUnits = warehouseModel.getUnitsByWarehouse();
            var orders = orderModel.getAll();
            var abcRows = WarehouseAlgorithms.analyzeAbcAndEoq(
                    products, allMovements, new BigDecimal("500"), 0.20);
            int pendingOrders = (int) orders.stream().filter(o -> o.status() == OrderStatus.PENDING).count();

            overviewView.render(products, allMovements, recent, warehouses, warehouseUnits, abcRows, pendingOrders);
            digitalTwinView.setData(products, orders);
            inventoryController.reload();
            ordersController.reload();
            movementsController.reload();
            intelligenceController.reload();
            forecastController.reload();
            securityApiController.reload();
            suppliersController.reload();
            warehousesController.reload();
            shell.showStatus("Synchronized " + products.size() + " SKUs across all modules", false);
        } catch (IllegalStateException e) {
            var cause = e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : "";
            shell.showStatus("Database error: " + e.getMessage() + cause, true);
        }
    }

    public void shutdown() {
        securityApiController.shutdown();
    }
}
