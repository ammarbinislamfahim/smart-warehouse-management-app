package view;

import java.util.List;
import java.util.function.Consumer;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import model.Order;
import model.Product;
import model.WarehouseLocation;
import model.WarehouseSimulation;
import model.WarehouseSimulation.CopilotResponse;

/**
 * Ctrl+K Natural-Language Warehouse Copilot command palette.
 */
public class CopilotDialog {
    private final Stage stage = new Stage();
    private final TextField inputField = new TextField();
    private final Label intentBadge = new Label("HELP");
    private final Label headlineLabel = new Label("Warehouse Copilot ready");
    private final Label detailLabel = new Label();
    private final ListView<Product> resultsList = new ListView<>();
    private final Button executeButton = new Button("Execute");

    private CopilotResponse currentResponse;

    public CopilotDialog(
            Window owner,
            List<Product> products,
            List<WarehouseLocation> warehouses,
            List<Order> orders,
            Consumer<CopilotResponse> onExecute
    ) {
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Warehouse Copilot · Natural Language Command");

        inputField.setPromptText("Try: expired in WH-CTG, dispatch 5 of P011, restock budget 45000, open 3d twin");
        inputField.getStyleClass().add("copilot-input");

        intentBadge.getStyleClass().add("mono-tag");
        headlineLabel.getStyleClass().add("section-title");
        detailLabel.getStyleClass().add("section-subtitle");
        detailLabel.setWrapText(true);

        resultsList.setPrefHeight(150);
        resultsList.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Product p, boolean empty) {
                super.updateItem(p, empty);
                if (empty || p == null) {
                    setText(null);
                } else {
                    setText(p.id() + " · " + p.name() + " · " + p.quantity() + " " + p.unit()
                            + " · " + UiFormat.money(p.price()) + " (" + p.status() + ")");
                }
            }
        });

        var chips = new FlowPane(6, 6);
        for (String example : List.of(
                "expired in WH-CTG",
                "dispatch 5 of P011",
                "restock budget 45000",
                "simulate route SO-2026-201",
                "open 3d twin",
                "verify ledger"
        )) {
            var btn = new Button(example);
            btn.getStyleClass().add("btn-inline");
            btn.setOnAction(e -> {
                inputField.setText(example);
                inputField.positionCaret(example.length());
            });
            chips.getChildren().add(btn);
        }

        Runnable refresh = () -> {
            currentResponse = WarehouseSimulation.parseCopilotCommand(
                    inputField.getText(), products, warehouses, orders);
            intentBadge.setText(currentResponse.intent().name());
            headlineLabel.setText(currentResponse.headline());
            detailLabel.setText(currentResponse.detail());
            resultsList.setItems(FXCollections.observableArrayList(currentResponse.matchedProducts()));
            boolean hasRows = !currentResponse.matchedProducts().isEmpty();
            resultsList.setVisible(hasRows);
            resultsList.setManaged(hasRows);
        };

        inputField.textProperty().addListener((o, a, b) -> refresh.run());
        inputField.setOnAction(e -> {
            if (currentResponse != null) {
                stage.close();
                onExecute.accept(currentResponse);
            }
        });

        executeButton.getStyleClass().add("btn-accent");
        executeButton.setOnAction(e -> {
            if (currentResponse != null) {
                stage.close();
                onExecute.accept(currentResponse);
            }
        });
        var closeButton = new Button("Esc");
        closeButton.getStyleClass().add("btn-ghost");
        closeButton.setOnAction(e -> stage.close());

        var header = new HBox(8, intentBadge, headlineLabel, UiFormat.spacer(), closeButton);
        header.setAlignment(Pos.CENTER_LEFT);

        var footer = new HBox(8, UiFormat.spacer(), executeButton);
        footer.setAlignment(Pos.CENTER_RIGHT);

        var root = new VBox(10, inputField, chips, header, detailLabel, resultsList, footer);
        root.setPadding(new Insets(16));
        root.setStyle("-fx-background-color: #ffffff;");
        VBox.setVgrow(resultsList, Priority.ALWAYS);

        refresh.run();

        double width = owner != null ? Math.min(580, Math.max(330, owner.getWidth() - 32)) : 560;
        var scene = new Scene(root, width, 400);
        scene.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                stage.close();
            }
        });
        var css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        stage.setScene(scene);
        stage.setMinWidth(330);
    }

    public void show() {
        stage.show();
        inputField.requestFocus();
    }
}
