package view;

import java.util.List;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import model.QrMatrixGenerator;
import model.WarehouseHttpServer.ApiLogEntry;
import model.WarehouseSimulation.AnomalyAlert;
import view.ResponsiveLayout.ResponsiveSplitPane;

/**
 * Statistical Z-Score Anomaly Radar, SHA-256 Chain Status, and Live Embedded REST API Console.
 */
public class SecurityApiView {
    private final ResponsiveSplitPane root;

    public final Button scanAnomaliesButton = new Button("Scan anomalies");
    public final Button verifyLedgerButton = new Button("Verify audit trail");
    public final TableView<AnomalyAlert> anomalyTable = new TableView<>();
    public final TableView<ApiLogEntry> apiLogTable = new TableView<>();

    public final Label serverStatusTag = new Label("Sync Stopped");
    public final Label serverUrlTag = new Label("Not listening");
    public final Label accessKeyTag = new Label("••••••••••");
    public final Button revealKeyButton = new Button("Show");
    public final Button rotateKeyButton = new Button("Rotate Key");
    public final Canvas pairingQrCanvas = new Canvas(148, 148);
    public final CheckBox lanToggleCheck = new CheckBox("Allow LAN devices");
    public final Button toggleServerButton = new Button("Start Scanner Sync");
    public final Button launchScannerButton = new Button("Launch Handheld Scanner");
    private String currentToken = "";
    private boolean keyRevealed = false;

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
        setServerState(running, port, false, "");
    }

    public void setServerState(boolean running, int port, boolean allowLan) {
        setServerState(running, port, allowLan, currentToken);
    }

    public void setServerState(boolean running, int port, boolean allowLan, String token) {
        this.currentToken = token == null ? "" : token;
        serverStatusTag.setText(running ? (allowLan ? "Sync Active (LAN)" : "Sync Active") : "Sync Stopped");
        serverStatusTag.setStyle(running
                ? "-fx-background-color: #ecfdf5; -fx-text-fill: #047857; -fx-border-color: #a7f3d0;"
                : "-fx-background-color: #f1f5f9; -fx-text-fill: #475569;");
        String resolvedUrl;
        if (!running) {
            resolvedUrl = "Not listening";
            serverUrlTag.setText(resolvedUrl);
        } else if (allowLan) {
            var ips = model.WarehouseHttpServer.detectLanIpv4Addresses();
            resolvedUrl = ips.isEmpty() ? "http://127.0.0.1:" + port : "http://" + ips.get(0) + ":" + port;
            serverUrlTag.setText(resolvedUrl);
        } else {
            resolvedUrl = "http://127.0.0.1:" + port;
            serverUrlTag.setText(resolvedUrl);
        }
        updateKeyMask();
        // The QR carries the address only. The phone still asks for a sign-in,
        // so a photo of this screen is not a way into the data.
        drawPairingQr(running ? "{\"u\":\"" + resolvedUrl + "\"}" : null);
        toggleServerButton.setText(running ? "Stop Scanner Sync" : "Start Scanner Sync");
    }

    public void toggleRevealKey() {
        keyRevealed = !keyRevealed;
        revealKeyButton.setText(keyRevealed ? "Hide" : "Show");
        updateKeyMask();
    }

    private void updateKeyMask() {
        if (currentToken.isEmpty()) {
            accessKeyTag.setText("Unavailable");
        } else {
            accessKeyTag.setText(keyRevealed ? currentToken : "••••••••••");
        }
    }

    private void drawPairingQr(String payload) {
        GraphicsContext gc = pairingQrCanvas.getGraphicsContext2D();
        double w = pairingQrCanvas.getWidth();
        double h = pairingQrCanvas.getHeight();
        gc.setFill(Color.WHITE);
        gc.fillRect(0, 0, w, h);
        if (payload == null) {
            gc.setFill(Color.web("#94a3b8"));
            gc.fillText("Server Offline", 34, h / 2.0);
            return;
        }
        try {
            boolean[][] m = QrMatrixGenerator.encode(payload);
            int n = m.length;
            int quiet = 2;
            double cell = Math.min(w, h) / (n + quiet * 2);
            double ox = (w - cell * n) / 2.0;
            double oy = (h - cell * n) / 2.0;
            gc.setFill(Color.web("#0f172a"));
            for (int r = 0; r < n; r++) {
                for (int c = 0; c < n; c++) {
                    if (m[r][c]) {
                        gc.fillRect(ox + c * cell, oy + r * cell, Math.ceil(cell), Math.ceil(cell));
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
    }

    private VBox buildMainPane() {
        var title = new Label("Anomaly & Fraud Radar");
        title.getStyleClass().add("section-title");
        var sub = new Label("Detects unusual dispatch spikes, negative margins, expired stock, and audit mismatches");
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

        var logTitle = new Label("Live Scanner Sync Activity");
        logTitle.getStyleClass().add("section-title");
        apiLogTable.getColumns().add(UiFormat.monoColumn("Time", 76, ApiLogEntry::time));
        apiLogTable.getColumns().add(UiFormat.monoColumn("Method", 68, ApiLogEntry::method));
        apiLogTable.getColumns().add(UiFormat.monoColumn("Endpoint", 130, ApiLogEntry::path));
        apiLogTable.getColumns().add(UiFormat.numberColumn("HTTP", 58, e -> String.valueOf(e.status())));
        apiLogTable.getColumns().add(UiFormat.textColumn("Result", 240, ApiLogEntry::detail));
        apiLogTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        apiLogTable.setPrefHeight(185);
        apiLogTable.setPlaceholder(new Label("Start Scanner Sync and use Handheld Scanner to see live activity"));

        var logCard = new VBox(8, logTitle, apiLogTable);
        logCard.getStyleClass().add("card");

        return new VBox(14, anomalyCard, logCard);
    }

    private VBox buildApiControlCard() {
        var title = new Label("Multi-Terminal Scanner Sync");
        title.getStyleClass().add("section-title");
        var sub = new Label("Connect handheld terminals on your network for live inventory sync");
        sub.getStyleClass().add("section-subtitle");
        sub.setWrapText(true);

        lanToggleCheck.setSelected(true);
        serverStatusTag.getStyleClass().add("mono-tag");
        serverUrlTag.getStyleClass().add("mono-tag");
        accessKeyTag.getStyleClass().add("mono-tag");

        revealKeyButton.getStyleClass().add("btn-ghost");
        rotateKeyButton.getStyleClass().add("btn-ghost");
        toggleServerButton.getStyleClass().add("btn-primary");
        toggleServerButton.setMaxWidth(Double.MAX_VALUE);
        launchScannerButton.getStyleClass().add("btn-accent");
        launchScannerButton.setMaxWidth(Double.MAX_VALUE);

        var qrBox = new VBox(4, pairingQrCanvas);
        qrBox.setAlignment(Pos.CENTER);
        qrBox.setStyle("-fx-background-color: #ffffff; -fx-padding: 8; -fx-background-radius: 10; -fx-border-color: #e2e8f0; -fx-border-radius: 10;");

        var keyRow = new HBox(6, accessKeyTag, UiFormat.spacer(), revealKeyButton, rotateKeyButton);
        keyRow.setAlignment(Pos.CENTER_LEFT);

        var card = new VBox(10,
                new VBox(2, title, sub),
                new HBox(8, UiFormat.fieldLabel("Status"), UiFormat.spacer(), serverStatusTag),
                UiFormat.fieldLabel("Scan QR in mobile app to find this server"),
                qrBox,
                UiFormat.fieldLabel("Device Pairing Key (Wi-Fi discovery)"),
                keyRow,
                UiFormat.fieldLabel("Endpoint (sign-in required)"),
                serverUrlTag,
                lanToggleCheck,
                toggleServerButton,
                launchScannerButton
        );
        card.getStyleClass().add("card");
        return card;
    }
}
