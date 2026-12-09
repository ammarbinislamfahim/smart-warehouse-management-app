package view;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import model.Product;
import model.StockMovement.MovementType;

/**
 * Independent mobile-proportioned JavaFX Handheld Scanner terminal communicating
 * over real HTTP/REST with the main workstation's embedded server.
 */
public class HandheldScannerWindow {
    private final HttpClient http = HttpClient.newHttpClient();
    private final int port;
    private final String accessToken;
    private final Stage stage = new Stage();

    private final ComboBox<String> skuBox = new ComboBox<>();
    private final ComboBox<MovementType> modeBox = new ComboBox<>();
    private final TextField qtyField = new TextField("5");
    private final TextField refField = new TextField("SCAN-HANDHELD-01");
    private final TextArea responseBox = new TextArea();
    private final Label endpointLabel = new Label();

    public HandheldScannerWindow(int port, List<Product> initialProducts) {
        this(port, "", initialProducts);
    }

    public HandheldScannerWindow(int port, String accessToken, List<Product> initialProducts) {
        this.port = port;
        this.accessToken = accessToken == null ? "" : accessToken;
        stage.setTitle("Handheld Scanner Terminal");

        var title = new Label("Handheld Barcode Terminal");
        title.getStyleClass().add("section-title");
        endpointLabel.setText("Endpoint: http://127.0.0.1:" + port + "/api/scan");
        endpointLabel.getStyleClass().add("mono-tag");

        skuBox.setEditable(true);
        skuBox.setItems(FXCollections.observableArrayList(
                initialProducts.stream().map(Product::id).toList()
        ));
        if (!initialProducts.isEmpty()) {
            skuBox.setValue(initialProducts.getFirst().id());
        }
        skuBox.setMaxWidth(Double.MAX_VALUE);

        modeBox.setItems(FXCollections.observableArrayList(
                MovementType.RECEIPT, MovementType.DISPATCH, MovementType.ADJUSTMENT
        ));
        modeBox.setValue(MovementType.RECEIPT);
        modeBox.setMaxWidth(Double.MAX_VALUE);

        var sendBtn = new Button("Transmit HTTP Scan");
        sendBtn.getStyleClass().add("btn-accent");
        sendBtn.setMaxWidth(Double.MAX_VALUE);
        sendBtn.setOnAction(e -> transmitScan());

        var pingBtn = new Button("Ping /api/analytics");
        pingBtn.getStyleClass().add("btn-ghost");
        pingBtn.setMaxWidth(Double.MAX_VALUE);
        pingBtn.setOnAction(e -> fetchAnalytics());

        responseBox.setEditable(false);
        responseBox.setWrapText(true);
        responseBox.setPrefRowCount(8);
        responseBox.setText("Ready. Select a SKU and tap Transmit Scan to update live inventory.");
        responseBox.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11.5px;");
        VBox.setVgrow(responseBox, Priority.ALWAYS);

        var btnRow = new HBox(8, sendBtn, pingBtn);
        HBox.setHgrow(sendBtn, Priority.ALWAYS);
        HBox.setHgrow(pingBtn, Priority.ALWAYS);

        var root = new VBox(10,
                title,
                endpointLabel,
                UiFormat.fieldLabel("Scanned SKU"), skuBox,
                UiFormat.fieldLabel("Operation"), modeBox,
                UiFormat.fieldLabel("Quantity"), qtyField,
                UiFormat.fieldLabel("Reference"), refField,
                btnRow,
                UiFormat.fieldLabel("Live HTTP JSON Response"),
                responseBox
        );
        root.setPadding(new Insets(16));
        root.setAlignment(Pos.TOP_LEFT);
        root.setStyle("-fx-background-color: #f6f7f9;");

        var scene = new Scene(root, 375, 560);
        var css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        stage.setScene(scene);
        stage.setMinWidth(340);
        stage.setMinHeight(480);
    }

    public void show() {
        stage.show();
        stage.toFront();
    }

    private void transmitScan() {
        String sku = skuBox.getEditor().getText().trim();
        if (sku.isEmpty() && skuBox.getValue() != null) {
            sku = skuBox.getValue().trim();
        }
        MovementType type = modeBox.getValue();
        String qty = qtyField.getText().trim();
        String ref = refField.getText().trim();

        String form = "sku=" + enc(sku)
                + "&type=" + enc(type.name())
                + "&qty=" + enc(qty)
                + "&ref=" + enc(ref);
        // No operator field: the server stamps whoever's session token we send.

        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/scan"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("X-Warehouse-Token", accessToken)
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();

        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(res -> Platform.runLater(() ->
                        responseBox.setText("HTTP " + res.statusCode() + "\n" + res.body())))
                .exceptionally(ex -> {
                    Platform.runLater(() -> responseBox.setText("HTTP Error: " + ex.getMessage()));
                    return null;
                });
    }

    private void fetchAnalytics() {
        var req = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/analytics"))
                .header("X-Warehouse-Token", accessToken)
                .GET()
                .build();
        http.sendAsync(req, HttpResponse.BodyHandlers.ofString())
                .thenAccept(res -> Platform.runLater(() ->
                        responseBox.setText("GET /api/analytics -> HTTP " + res.statusCode() + "\n" + res.body())))
                .exceptionally(ex -> {
                    Platform.runLater(() -> responseBox.setText("HTTP Error: " + ex.getMessage()));
                    return null;
                });
    }

    private static String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }
}
