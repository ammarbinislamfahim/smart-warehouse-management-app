package controller;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.function.BiConsumer;

import javafx.application.Platform;
import model.Database;
import model.DesktopSession;
import model.DiscoveryResponder;
import model.OrderModel;
import model.ProductModel;
import model.StockMovementModel;
import model.SupplierModel;
import model.WarehouseHttpServer;
import model.SyncConfig;
import model.WarehouseModel;
import model.WarehouseSimulation;
import view.HandheldScannerWindow;
import view.SecurityApiView;

/**
 * Controller for Z-score anomaly detection, SHA-256 verification, and the embedded REST API server.
 */
public class SecurityApiController {
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final ProductModel productModel;
    private final StockMovementModel movementModel;
    private final SecurityApiView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;
    private final WarehouseHttpServer httpServer;
    private final DiscoveryResponder discovery;

    public SecurityApiController(
            Database db,
            ProductModel productModel,
            OrderModel orderModel,
            StockMovementModel movementModel,
            SupplierModel supplierModel,
            WarehouseModel warehouseModel,
            SecurityApiView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.productModel = productModel;
        this.movementModel = movementModel;
        this.view = view;
        this.statusCallback = statusCallback;
        this.onDataChanged = onDataChanged;

        this.httpServer = new WarehouseHttpServer(
                db,
                productModel,
                orderModel,
                movementModel,
                supplierModel,
                warehouseModel,
                entry -> Platform.runLater(() -> view.appendApiLog(entry)),
                () -> Platform.runLater(onDataChanged)
        );

        // Lets phones on the same Wi-Fi find this workstation without a QR scan.
        this.discovery = new DiscoveryResponder(httpServer, this::logDiscovery);

        wireEvents();
        startServer();
    }

    private void logDiscovery(String message) {
        Platform.runLater(() -> view.appendApiLog(new WarehouseHttpServer.ApiLogEntry(
                LocalTime.now().format(TIME_FMT), "DISCOVER",
                "udp:" + SyncConfig.DISCOVERY_PORT, 200, message)));
    }

    private void wireEvents() {
        view.scanAnomaliesButton.setOnAction(e -> {
            reload();
            statusCallback.accept("Completed statistical anomaly & fraud scan", false);
        });
        view.verifyLedgerButton.setOnAction(e -> {
            var report = movementModel.verifyLedgerIntegrity();
            reload();
            statusCallback.accept(report.detail(), !report.valid());
        });
        view.toggleServerButton.setOnAction(e -> {
            if (httpServer.isRunning()) {
                httpServer.stop();
                discovery.stop();
                view.setServerState(false, -1, view.lanToggleCheck.isSelected());
                statusCallback.accept("Scanner sync stopped", false);
            } else {
                startServer();
                statusCallback.accept("Scanner sync running on port " + httpServer.getPort(), false);
            }
        });
        view.lanToggleCheck.setOnAction(e -> {
            if (httpServer.isRunning()) {
                httpServer.stop();
                startServer();
                statusCallback.accept(
                        view.lanToggleCheck.isSelected()
                                ? "Scanner sync accepting LAN devices on port " + httpServer.getPort()
                                : "Scanner sync restricted to local device on port " + httpServer.getPort(),
                        false);
            }
        });
        view.revealKeyButton.setOnAction(e -> view.toggleRevealKey());
        view.rotateKeyButton.setOnAction(e -> {
            String nextKey = httpServer.rotateAccessToken();
            view.setServerState(httpServer.isRunning(), httpServer.getPort(),
                    view.lanToggleCheck.isSelected(), nextKey);
            statusCallback.accept("Rotated the device pairing key — phones will rediscover this server", false);
        });
        view.launchScannerButton.setOnAction(e -> openScannerWindow());
    }

    public void startServer() {
        boolean allowLan = view.lanToggleCheck.isSelected();
        int port = httpServer.start(8085, allowLan);
        view.setServerState(true, port, allowLan, httpServer.getAccessToken());
        // Only answer discovery probes when LAN devices are actually allowed in.
        if (allowLan) {
            discovery.start();
        } else {
            discovery.stop();
        }
    }

    public void openScannerWindow() {
        if (!httpServer.isRunning()) {
            startServer();
        }
        // The scanner is just another API client, so it uses the signed-in user's session.
        new HandheldScannerWindow(httpServer.getPort(), DesktopSession.token(), productModel.getAll()).show();
    }

    public void reload() {
        var products = productModel.getAll();
        var movements = movementModel.getAllChronological();
        var integrity = movementModel.verifyLedgerIntegrity();
        var alerts = WarehouseSimulation.detectAnomalies(products, movements, integrity);
        view.showAnomalies(alerts);
    }

    public void shutdown() {
        discovery.stop();
        httpServer.stop();
    }
}
