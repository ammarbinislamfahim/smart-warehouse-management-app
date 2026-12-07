package model;

import java.util.List;

/**
 * RFC 4180 compliant CSV serializer with spreadsheet-formula neutralization on text fields.
 */
public final class CsvExporter {
    private CsvExporter() {
    }

    public static String escapeField(String value) {
        if (value == null) {
            return "\"\"";
        }
        String safe = value;
        if (!safe.isEmpty()) {
            char first = safe.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@') {
                // Prevent spreadsheet formula injection while keeping numeric columns unquoted elsewhere.
                safe = "'" + safe;
            }
        }
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }

    public static String exportProducts(List<Product> products) {
        var sb = new StringBuilder("ID,Name,Category,Warehouse,Bin,Quantity,Unit,Reorder Level,Cost Price (Tk),Unit Price (Tk),Stock Value (Tk),Making Date,Expiry Date,Expiry Status,Stock Health\n");
        for (var p : products) {
            sb.append(escapeField(p.id())).append(',')
                    .append(escapeField(p.name())).append(',')
                    .append(escapeField(p.category())).append(',')
                    .append(escapeField(p.warehouseId() == null ? "" : p.warehouseId())).append(',')
                    .append(escapeField(p.binLocation())).append(',')
                    .append(p.quantity()).append(',')
                    .append(escapeField(p.unit())).append(',')
                    .append(p.reorderLevel()).append(',')
                    .append(p.costPrice().toPlainString()).append(',')
                    .append(p.price().toPlainString()).append(',')
                    .append(p.stockValue().toPlainString()).append(',')
                    .append(p.makingDate()).append(',')
                    .append(p.expiryDate()).append(',')
                    .append(escapeField(p.status())).append(',')
                    .append(escapeField(p.stockHealth()))
                    .append('\n');
        }
        return sb.toString();
    }

    public static String exportMovements(List<StockMovement> movements) {
        var sb = new StringBuilder("ID,Timestamp,Product ID,Product Name,Warehouse,Type,Delta,Before,After,Reference,Reason,Operator\n");
        for (var m : movements) {
            sb.append(m.id()).append(',')
                    .append(m.createdAt() == null ? "" : m.createdAt()).append(',')
                    .append(escapeField(m.productId())).append(',')
                    .append(escapeField(m.productName())).append(',')
                    .append(escapeField(m.warehouseId() == null ? "" : m.warehouseId())).append(',')
                    .append(escapeField(m.type().label())).append(',')
                    .append(m.quantityDelta()).append(',')
                    .append(m.quantityBefore()).append(',')
                    .append(m.quantityAfter()).append(',')
                    .append(escapeField(m.referenceNo())).append(',')
                    .append(escapeField(m.reason())).append(',')
                    .append(escapeField(m.createdBy()))
                    .append('\n');
        }
        return sb.toString();
    }
}
