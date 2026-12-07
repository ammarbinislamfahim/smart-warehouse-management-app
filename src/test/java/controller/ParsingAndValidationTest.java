package controller;

import static org.junit.Assert.assertEquals;

import java.math.BigDecimal;

import org.junit.Test;

public class ParsingAndValidationTest {

    @Test
    public void parsesMoneyWithDotOrCommaAndRejectsNonFinite() {
        assertEquals(new BigDecimal("12.50"), InventoryController.parseMoney("12.5", "Price", false));
        assertEquals(new BigDecimal("12.50"), InventoryController.parseMoney(" 12,50 ", "Price", false));
        assertEquals(BigDecimal.ZERO, InventoryController.parseMoney("", "Cost", true));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsInfinityPriceString() {
        InventoryController.parseMoney("Infinity", "Price", false);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNaNPriceString() {
        InventoryController.parseMoney("NaN", "Price", false);
    }

    @Test
    public void parsesNonNegativeIntegers() {
        assertEquals(0, InventoryController.parseNonNegativeInt("0", "Qty"));
        assertEquals(42, InventoryController.parseNonNegativeInt(" 42 ", "Qty"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsNegativeIntegers() {
        InventoryController.parseNonNegativeInt("-3", "Qty");
    }
}
