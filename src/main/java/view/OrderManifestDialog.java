package view;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.print.PrinterJob;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import model.Order;

/**
 * Branded printable order manifest & invoice preview (BDT / Tk) with native JavaFX PrinterJob support.
 */
public class OrderManifestDialog {
    private final Stage stage = new Stage();

    public OrderManifestDialog(Window owner, Order order, boolean ledgerIntact) {
        if (owner != null) {
            stage.initOwner(owner);
        }
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle("Order Manifest · " + order.id());

        var docBox = buildDocumentSheet(order, ledgerIntact);

        var printStatus = new Label("");
        printStatus.getStyleClass().add("section-subtitle");

        var printBtn = new Button("Print / Save PDF");
        printBtn.getStyleClass().add("btn-accent");
        printBtn.setOnAction(e -> {
            PrinterJob job = PrinterJob.createPrinterJob();
            if (job == null) {
                printStatus.setText("No system printer or PDF driver configured");
                return;
            }
            if (job.showPrintDialog(stage)) {
                boolean ok = job.printPage(docBox);
                if (ok) {
                    job.endJob();
                    printStatus.setText("Sent manifest " + order.id() + " to printer");
                } else {
                    printStatus.setText("Printing failed");
                }
            }
        });

        var closeBtn = new Button("Close");
        closeBtn.getStyleClass().add("btn-ghost");
        closeBtn.setOnAction(e -> stage.close());

        var footer = new HBox(10, printStatus, UiFormat.spacer(), printBtn, closeBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        var outer = new VBox(12, docBox, footer);
        outer.setPadding(new Insets(14));
        outer.setStyle("-fx-background-color: #f1f5f9;");

        var scene = new Scene(outer, 560, 520);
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
        stage.setResizable(false);
    }

    public void show() {
        stage.show();
        stage.toFront();
    }

    private VBox buildDocumentSheet(Order order, boolean ledgerIntact) {
        var company = new Label("BANGLADESH WAREHOUSE OPERATIONS");
        company.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: #047857;");
        var title = new Label(order.type().label() + " Manifest · " + order.id());
        title.setStyle("-fx-font-size: 17px; -fx-font-weight: 600; -fx-text-fill: #0f172a;");
        var meta = new Label(String.format(
                "Partner: %s   ·   Warehouse: %s   ·   Status: %s%nOrder date: %s   ·   Expected: %s",
                order.partnerName(),
                order.warehouseId() == null ? "Main Hub" : order.warehouseId(),
                order.status().label(),
                order.orderDate(),
                order.expectedDate()
        ));
        meta.setStyle("-fx-font-size: 12px; -fx-text-fill: #475569;");

        var grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(8);
        grid.add(headerCell("SKU"), 0, 0);
        grid.add(headerCell("Product"), 1, 0);
        grid.add(headerCell("Qty"), 2, 0);
        grid.add(headerCell("Unit Price"), 3, 0);
        grid.add(headerCell("Line Total"), 4, 0);

        int row = 1;
        for (var item : order.items()) {
            grid.add(monoCell(item.productId()), 0, row);
            var prodLbl = new Label(item.productName());
            prodLbl.setStyle("-fx-text-fill: #0f172a; -fx-font-size: 12px;");
            GridPane.setHgrow(prodLbl, Priority.ALWAYS);
            grid.add(prodLbl, 1, row);
            grid.add(monoCell(String.valueOf(item.quantity())), 2, row);
            grid.add(monoCell(UiFormat.money(item.unitPrice())), 3, row);
            grid.add(monoCell(UiFormat.money(item.lineTotal())), 4, row);
            row++;
        }

        var totalUnits = new Label("Total units: " + order.totalUnits());
        totalUnits.setStyle("-fx-font-size: 12.5px; -fx-text-fill: #334155;");
        var totalAmt = new Label("Grand total: " + UiFormat.money(order.totalAmount()));
        totalAmt.setStyle("-fx-font-size: 15px; -fx-font-weight: 600; -fx-text-fill: #0f172a;");

        var totalsRow = new HBox(12, totalUnits, UiFormat.spacer(), totalAmt);
        totalsRow.setAlignment(Pos.CENTER_LEFT);

        var auditStamp = new Label(ledgerIntact
                ? "Audit verification: SHA-256 hash chain intact"
                : "Audit warning: SHA-256 ledger integrity requires review");
        auditStamp.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 11px; -fx-text-fill: "
                + (ledgerIntact ? "#047857;" : "#b91c1c;"));

        var sheet = new VBox(12,
                new VBox(3, company, title, meta),
                new Separator(),
                grid,
                new Separator(),
                totalsRow,
                auditStamp
        );
        sheet.setPadding(new Insets(20));
        sheet.setStyle("-fx-background-color: #ffffff; -fx-border-color: #cbd5e1; -fx-border-radius: 8; -fx-background-radius: 8;");
        VBox.setVgrow(sheet, Priority.ALWAYS);
        return sheet;
    }

    private Label headerCell(String text) {
        var lbl = new Label(text);
        lbl.setStyle("-fx-font-size: 11px; -fx-font-weight: 600; -fx-text-fill: #64748b;");
        return lbl;
    }

    private Label monoCell(String text) {
        var lbl = new Label(text);
        lbl.setStyle("-fx-font-family: 'JetBrains Mono', monospace; -fx-font-size: 12px; -fx-text-fill: #0f172a;");
        return lbl;
    }
}
