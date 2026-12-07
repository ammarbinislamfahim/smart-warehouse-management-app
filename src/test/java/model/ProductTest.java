package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;

import org.junit.Test;

public class ProductTest {

    @Test
    public void normalizesFieldsAndComputesExactMonetaryValues() {
        var p = new Product(
                " SKU-10 ",
                " Whole Milk 1L ",
                " Dairy ",
                "SUP-01",
                "WH-COLD",
                "c-01-02",
                LocalDate.now().minusDays(5),
                LocalDate.now().plusDays(45),
                new BigDecimal("0.10"),
                new BigDecimal("0.30"),
                3,
                5,
                "Carton"
        );

        assertEquals("SKU-10", p.id());
        assertEquals("whole milk 1l", p.name());
        assertEquals("Dairy", p.category());
        assertEquals("C-01-02", p.binLocation());
        assertEquals("carton", p.unit());
        assertEquals(new BigDecimal("0.90"), p.stockValue());
        assertEquals(new BigDecimal("0.30"), p.costValue());
        assertTrue(p.isLowStock());
        assertFalse(p.isOutOfStock());
        assertFalse(p.isExpired());
        assertFalse(p.isExpiringSoon());
        assertEquals("In date", p.status());
    }

    @Test
    public void expiryStatusBoundariesWorkCorrectly() {
        var make = LocalDate.now().minusDays(20);
        var expired = new Product("P1", "expired", make, LocalDate.now().minusDays(1), 1.00, 10);
        var today = new Product("P2", "today", make, LocalDate.now(), 1.00, 10);
        var boundary = new Product("P3", "boundary", make, LocalDate.now().plusDays(Product.EXPIRY_WARNING_DAYS), 1.00, 10);
        var safe = new Product("P4", "safe", make, LocalDate.now().plusDays(Product.EXPIRY_WARNING_DAYS + 1), 1.00, 10);

        assertTrue(expired.isExpired());
        assertFalse(expired.isExpiringSoon());
        assertEquals("Expired 1d ago", expired.status());

        assertFalse(today.isExpired());
        assertTrue(today.isExpiringSoon());
        assertEquals("Expires today", today.status());

        assertTrue(boundary.isExpiringSoon());
        assertFalse(safe.isExpiringSoon());
        assertEquals("In date", safe.status());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsExpiryNotAfterMakingDate() {
        var d = LocalDate.now();
        new Product("P1", "milk", d, d, 1.50, 5);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsPriceAboveDatabaseMaximum() {
        new Product(
                "P1", "item", "General", null, null, "A-01-01",
                LocalDate.now().minusDays(1), LocalDate.now().plusDays(10),
                BigDecimal.ZERO, new BigDecimal("100000000.00"), 1, 1, "pcs"
        );
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNegativeQuantity() {
        new Product("P1", "item", LocalDate.now().minusDays(1), LocalDate.now().plusDays(10), 2.00, -1);
    }
}
