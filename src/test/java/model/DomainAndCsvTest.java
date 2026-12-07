package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import model.Order.OrderStatus;
import model.Order.OrderType;
import model.StockMovement.MovementType;
import org.junit.Test;

public class DomainAndCsvTest {

    @Test
    public void escapesSqlLikeWildcardsLiterally() {
        assertEquals("100\\%\\_test\\\\", Database.escapeLike("100%_test\\"));
        assertEquals("%50\\%\\_off%", Database.likeContains(" 50%_OFF "));
    }

    @Test
    public void computesSignedMovementDeltas() {
        assertEquals(15, StockMovementModel.computeSignedDelta(MovementType.RECEIPT, 15));
        assertEquals(4, StockMovementModel.computeSignedDelta(MovementType.RETURN, 4));
        assertEquals(-8, StockMovementModel.computeSignedDelta(MovementType.DISPATCH, 8));
        assertEquals(-12, StockMovementModel.computeSignedDelta(MovementType.EXPIRED_WRITEOFF, 12));
        assertEquals(-5, StockMovementModel.computeSignedDelta(MovementType.ADJUSTMENT, -5));
        assertEquals(9, StockMovementModel.computeSignedDelta(MovementType.ADJUSTMENT, 9));
        assertEquals(0, StockMovementModel.computeSignedDelta(MovementType.TRANSFER, 50));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsZeroAdjustmentDelta() {
        StockMovementModel.computeSignedDelta(MovementType.ADJUSTMENT, 0);
    }

    @Test
    public void orderTotalsAggregateCorrectly() {
        var items = List.of(
                new OrderItem(1, "PO-1", "P001", "milk", 10, new BigDecimal("1.25")),
                new OrderItem(2, "PO-1", "P002", "cheese", 4, new BigDecimal("3.50"))
        );
        var order = new Order(
                "PO-1", OrderType.PURCHASE, "Green Valley", "SUP-01", "WH-COLD",
                OrderStatus.PENDING, LocalDate.now(), LocalDate.now().plusDays(2), "", items
        );

        assertEquals(14, order.totalUnits());
        assertEquals(new BigDecimal("26.50"), order.totalAmount());
    }

    @Test
    public void csvEscapesQuotesCommasAndFormulas() {
        assertEquals("\"milk, \"\"fresh\"\" 1l\"", CsvExporter.escapeField("milk, \"fresh\" 1l"));
        assertEquals("\"'=SUM(A1:A5)\"", CsvExporter.escapeField("=SUM(A1:A5)"));

        var product = new Product(
                "P1", "olive \"extra\", virgin", LocalDate.now().minusDays(2),
                LocalDate.now().plusDays(90), 9.50, 4
        );
        String csv = CsvExporter.exportProducts(List.of(product));
        assertTrue(csv.contains("\"olive \"\"extra\"\", virgin\""));
        assertTrue(csv.contains(",4,\"pcs\",10,0.00,9.50,38.00,"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsZeroWarehouseCapacity() {
        new WarehouseLocation("WH-1", "Main", "Addr", "Mgr", 0, true);
    }
}
