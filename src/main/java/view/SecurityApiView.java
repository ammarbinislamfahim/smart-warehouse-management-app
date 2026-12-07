package view;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import model.WarehouseHttpServer.ApiLogEntry;
import model.WarehouseSimulation.AnomalyAlert;
import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Statistical Z-Score Anomaly Radar, SHA-256 Chain Status, and Live Embedded REST API Console.
 */
public class SecurityApiView {
    private final ResponsiveSplitPane root;

    public final Button scanAnomaliesButton = new Button("Scan anomalies");
    public final Button verifyLedgerButton = new Button("Verify SHA-256 chain");
    public final TableView<AnomalyAlert> anomalyTable = new TableView<>();
    public final TableView<ApiLogEntry> apiLogTable = new TableView<>();

    public final Label serverStatusTag = new Label("API Stopped");
    public final Label serverUrlTag = new Label("http://127.0.0.1:8085");
    public final CheckBox lanToggleCheck = new CheckBox("Allow LAN devices (0.0.0.0)");
    public final Button toggleServerButton = new Button("Start REST API");
    public final Button launchScannerButton = new Button("Launch Handheld Scanner");

    public SecurityApiView() {
        root = new ResponsiveSplitPane(buildMainPane(), buildApiControlCard(), 310);
    }

    public Node getRoot() {
        return root;
    }

    public void showAnomalies(List<AnomalyAlert> alerts) {
        anomalyTable.setItems(FXCollections.observableArrayList(alerts));
    }

    public void appendApiLog(ApiLogEntry entry) {
        apiLogTable.getItems().add(0, entry);
        if (apiLogTable.getItems().size() > 60) {
            apiLogTable.getItems().remove(60, apiLogTable.getItems().size());
        }
    }

    public void setServerState(boolean running, int port) {
        setServerState(running, port, false);
    }

    public void setServerState(boolean running, int port, boolean allowLan) {
        serverStatusTag.setText(running ? (allowLan ? "REST API (LAN)" : "REST API Active") : "REST API Stopped");
        serverStatusTag.setStyle(running
                ? "-fx-background-color: #ecfdf5; -fx-text-fill: #047857; -fx-border-color: #a7f3d0;"
                : "-fx-background-color: #f1f5f9; -fx-text-fill: #475569;");
        serverUrlTag.setText(running
                ? "http://" + (allowLan ? "<your-lan-ip>:" : "127.0.0.1:") + port
                : "Not listening");
        toggleServerButton.setText(running ? "Stop REST API" : "Start REST API");
    }

    private VBox buildMainPane() {
        var title = new Label("Statistical Anomaly & Fraud Radar");
        title.getStyleClass().add("section-title");
        var sub = new Label("Detects Z-score dispatch spikes, negative margins, expired stock, and SHA-256 tampering");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        scanAnomaliesButton.getStyleClass().add("btn-primary");
        verifyLedgerButton.getStyleClass().add("btn-accent");
        var toolbar = ResponsiveLayout.responsiveToolbar(
                new VBox(2, title, sub), scanAnomaliesButton, verifyLedgerButton);

        anomalyTable.getColumns().add(UiFormat.badgeColumn("Severity", 96, AnomalyAlert::severity,
                a -> switch (a.severity()) {
                    case "CRITICAL", "HIGH" -> "tone-danger";
                    default -> "tone-warn";
                }));
        anomalyTable.getColumns().add(UiFormat.textColumn("Category", 120, AnomalyAlert::category));
        anomalyTable.getColumns().add(UiFormat.monoColumn("Subject", 76, AnomalyAlert::subjectId));
        anomalyTable.getColumns().add(UiFormat.textColumn("Finding", 260, AnomalyAlert::summary));
        anomalyTable.getColumns().add(UiFormat.textColumn("Recommended action", 190, AnomalyAlert::recommendation));
        anomalyTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        anomalyTable.setPlaceholder(new Label("No statistical or security anomalies detected"));

        var anomalyCard = new VBox(10, toolbar, anomalyTable);
        anomalyCard.getStyleClass().add("card");
        VBox.setVgrow(anomalyTable, Priority.ALWAYS);
        VBox.setVgrow(anomalyCard, Priority.ALWAYS);

        var logTitle = new Label("Live Embedded HTTP REST Traffic");
        logTitle.getStyleClass().add("section-title");
        apiLogTable.getColumns().add(UiFormat.monoColumn("Time", 76, ApiLogEntry::time));
        apiLogTable.getColumns().add(UiFormat.monoColumn("Method", 68, ApiLogEntry::method));
        apiLogTable.getColumns().add(UiFormat.monoColumn("Endpoint", 130, ApiLogEntry::path));
        apiLogTable.getColumns().add(UiFormat.numberColumn("HTTP", 58, e -> String.valueOf(e.status())));
        apiLogTable.getColumns().add(UiFormat.textColumn("Result", 240, ApiLogEntry::detail));
        apiLogTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        apiLogTable.setPrefHeight(185);
        apiLogTable.setPlaceholder(new Label("Start the REST API and use Handheld Scanner to see live HTTP traffic"));

        var logCard = new VBox(8, logTitle, apiLogTable);
        logCard.getStyleClass().add("card");

        return new VBox(14, anomalyCard, logCard);
    }

    private VBox buildApiControlCard() {
        var title = new Label("Multi-Terminal HTTP Sync");
        title.getStyleClass().add("section-title");
        var sub = new Label("Pure-Java REST server pushing remote barcode scans into MariaDB and JavaFX live");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        serverStatusTag.getStyleClass().add("mono-tag");
        serverUrlTag.getStyleClass().add("mono-tag");

        toggleServerButton.getStyleClass().add("btn-primary");
        toggleServerButton.setMaxWidth(Double.MAX_VALUE);
        launchScannerButton.getStyleClass().add("btn-accent");
        launchScannerButton.setMaxWidth(Double.MAX_VALUE);

        var endpoints = new Label("""
                GET  /api/health
                GET  /api/products
                GET  /api/orders
                GET  /api/movements
                GET  /api/analytics
                POST /api/scan""");
        endpoints.getStyleClass().add("mono-tag");
        endpoints.setMaxWidth(Double.MAX_VALUE);

        var card = new VBox(10,
                new VBox(2, title, sub),
                new HBox(8, UiFormat.fieldLabel("Status"), UiFormat.spacer(), serverStatusTag),
                UiFormat.fieldLabel("Local endpoint"),
                serverUrlTag,
                lanToggleCheck,
                toggleServerButton,
                launchScannerButton,
                UiFormat.fieldLabel("Exposed JSON endpoints"),
                endpoints
        );
        card.getStyleClass().add("card");
        return card;
    }
}
