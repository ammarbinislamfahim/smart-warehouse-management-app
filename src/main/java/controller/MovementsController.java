package controller;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.function.BiConsumer;

import model.CsvExporter;
import model.DesktopSession;
import model.ProductModel;
import model.StockMovement.MovementType;
import model.StockMovementModel;
import view.MovementsView;

/**
 * Controller for the Stock Ledger workspace (audit trail search, movement recording, CSV export).
 */
public class MovementsController {
    private final StockMovementModel movementModel;
    private final ProductModel productModel;
    private final MovementsView view;
    private final BiConsumer<String, Boolean> statusCallback;
    private final Runnable onDataChanged;

    public MovementsController(
            StockMovementModel movementModel,
            ProductModel productModel,
            MovementsView view,
            BiConsumer<String, Boolean> statusCallback,
            Runnable onDataChanged
    ) {
        this.movementModel = movementModel;
        this.productModel = productModel;
        this.view = view;
        this.statusCallback = statusCallback;
        this.onDataChanged = onDataChanged;

        wireEvents();
        applySignedInUser();
    }

    /**
     * The operator on a ledger entry is whoever is signed in, not a name typed
     * into the form, so the audit trail cannot be fudged from this screen.
     */
    public void applySignedInUser() {
        view.operatorField.setText(DesktopSession.operatorName());
        view.operatorField.setEditable(false);
    }

    private void wireEvents() {
        view.searchField.textProperty().addListener((obs, o, n) -> guarded(this::refreshTable));
        view.typeFilter.setOnAction(e -> guarded(this::refreshTable));
        view.resetFilterButton.setOnAction(e -> {
            view.searchField.clear();
            view.typeFilter.setValue("All types");
            guarded(this::refreshTable);
        });
        view.recordButton.setOnAction(e -> guarded(this::recordMovement));
        view.verifyChainButton.setOnAction(e -> guarded(this::verifyChain));
        view.exportButton.setOnAction(e -> guarded(this::exportCsv));
    }

    public void reload() {
        view.setProductOptions(productModel.getAll());
        refreshTable();
        verifyChainQuiet();
    }

    private void verifyChainQuiet() {
        var report = movementModel.verifyLedgerIntegrity();
        view.setIntegrityStatus(report.valid(), report.valid()
                ? "Audit verified (" + report.totalChecked() + ")"
                : "Audit warning at #" + report.brokenAtId());
    }

    private void verifyChain() {
        var report = movementModel.verifyLedgerIntegrity();
        view.setIntegrityStatus(report.valid(), report.valid()
                ? "Audit verified (" + report.totalChecked() + ")"
                : "Audit warning at #" + report.brokenAtId());
        statusCallback.accept(report.detail(), !report.valid());
    }

    public void focusForm() {
        view.clearForm();
        view.productBox.requestFocus();
    }

    private void refreshTable() {
        String filterVal = view.typeFilter.getValue();
        MovementType type = (filterVal == null || "All types".equals(filterVal))
                ? null
                : MovementType.fromString(filterVal);
        var list = movementModel.search(view.searchField.getText(), type);
        view.showMovements(list);
    }

    private void recordMovement() {
        var product = view.productBox.getValue();
        if (product == null) {
            throw new IllegalArgumentException("Select a product SKU first");
        }
        var type = view.typeBox.getValue();
        int amount;
        try {
            amount = Integer.parseInt(view.amountField.getText().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Quantity must be a whole number");
        }
        var saved = movementModel.recordMovement(
                product.id(),
                type,
                amount,
                view.referenceField.getText(),
                view.reasonField.getText(),
                DesktopSession.operatorName()
        );
        view.clearForm();
        onDataChanged.run();
        statusCallback.accept("Recorded " + saved.formattedDelta() + " units for " + product.id(), false);
    }

    private void exportCsv() {
        var csv = CsvExporter.exportMovements(view.table.getItems());
        var file = Path.of("reports", "stock-ledger-" + LocalDate.now() + ".csv");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, csv);
        } catch (IOException e) {
            throw new IllegalStateException("Could not write stock ledger CSV", e);
        }
        statusCallback.accept("Exported stock ledger CSV to " + file.toAbsolutePath(), false);
    }

    private void guarded(Runnable action) {
        view.clearInlineError();
        try {
            action.run();
        } catch (IllegalArgumentException e) {
            view.showInlineError(e.getMessage());
            statusCallback.accept(e.getMessage(), true);
        } catch (IllegalStateException e) {
            var cause = e.getCause() != null ? " (" + e.getCause().getMessage() + ")" : "";
            String msg = "Database error: " + e.getMessage() + cause;
            view.showInlineError(msg);
            statusCallback.accept(msg, true);
        }
    }
}
