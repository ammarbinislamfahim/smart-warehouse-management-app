package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import model.StockMovement.MovementType;
import org.junit.Test;

public class AlgorithmsAndIntegrityTest {

    @Test
    public void verifiesValidSha256ChainAndDetectsTampering() {
        String h1 = StockMovementModel.computeEntryHash(
                StockMovementModel.GENESIS_HASH, "P001", MovementType.RECEIPT,
                20, 0, 20, "PO-1", "Initial intake", "Nadia"
        );
        String h2 = StockMovementModel.computeEntryHash(
                h1, "P001", MovementType.DISPATCH,
                -5, 20, 15, "SO-1", "Store dispatch", "Nadia"
        );

        var m1 = new StockMovement(1, "P001", "milk", "WH-1", MovementType.RECEIPT, 20, 0, 20,
                "PO-1", "Initial intake", "Nadia", null, StockMovementModel.GENESIS_HASH, h1);
        var m2 = new StockMovement(2, "P001", "milk", "WH-1", MovementType.DISPATCH, -5, 20, 15,
                "SO-1", "Store dispatch", "Nadia", null, h1, h2);

        var ok = StockMovementModel.verifyChain(List.of(m1, m2));
        assertTrue(ok.valid());
        assertEquals(2, ok.totalChecked());

        // Simulate someone tampering directly with quantity_delta on row #2 in SQL
        var tampered = new StockMovement(2, "P001", "milk", "WH-1", MovementType.DISPATCH, -2, 20, 18,
                "SO-1", "Store dispatch", "Nadia", null, h1, h2);
        var broken = StockMovementModel.verifyChain(List.of(m1, tampered));
        assertFalse(broken.valid());
        assertEquals(2L, broken.brokenAtId());
    }

    @Test
    public void abcAndEoqClassifyProductsByParetoValue() {
        var make = LocalDate.now().minusDays(10);
        var exp = LocalDate.now().plusDays(120);
        var pHigh = new Product("P1", "coffee", "Bev", null, null, "A-01-01",
                make, exp, new BigDecimal("800"), new BigDecimal("1200"), 50, 10, "bag");
        var pMid = new Product("P2", "oil", "Pantry", null, null, "A-02-01",
                make, exp, new BigDecimal("200"), new BigDecimal("300"), 20, 10, "bottle");
        var pLow = new Product("P3", "salt", "Dry", null, null, "D-01-01",
                make, exp, new BigDecimal("20"), new BigDecimal("40"), 10, 5, "pack");

        var rows = WarehouseAlgorithms.analyzeAbcAndEoq(
                List.of(pLow, pHigh, pMid), List.of(), new BigDecimal("500"), 0.20);

        assertEquals(3, rows.size());
        assertEquals("P1", rows.get(0).product().id());
        assertEquals("A", rows.get(0).abcClass());
        assertTrue(rows.get(0).eoqUnits() > 0);
    }

    @Test
    public void dpRestockStaysWithinBudgetAndSelectsHighPriorityItems() {
        var make = LocalDate.now().minusDays(10);
        var exp = LocalDate.now().plusDays(180);
        var p1 = new Product("P1", "olive oil", "Pantry", "S1", "W1", "A-01-01",
                make, exp, new BigDecimal("900"), new BigDecimal("1350"), 2, 10, "bottle");
        var p2 = new Product("P2", "rice 5kg", "Dry", "S1", "W1", "A-02-01",
                make, exp, new BigDecimal("800"), new BigDecimal("1050"), 4, 10, "bag");
        var p3 = new Product("P3", "salt", "Dry", "S1", "W1", "D-01-01",
                make, exp, new BigDecimal("30"), new BigDecimal("50"), 2, 10, "pack");

        var budget = new BigDecimal("18000");
        var plan = WarehouseAlgorithms.optimizeRestock(List.of(p1, p2, p3), budget);

        assertFalse(plan.items().isEmpty());
        assertTrue(plan.totalCost().compareTo(budget) <= 0);
        assertTrue(plan.projectedMargin().compareTo(BigDecimal.ZERO) > 0);
    }

    @Test
    public void twoOptPickRouteDoesNotExceedNaiveDistance() {
        var make = LocalDate.now().minusDays(5);
        var exp = LocalDate.now().plusDays(100);
        var pD = new Product("P1", "item d", "Cat", null, null, "D-05-01", make, exp, BigDecimal.TEN, BigDecimal.TEN, 20, 5, "pcs");
        var pA = new Product("P2", "item a", "Cat", null, null, "A-01-01", make, exp, BigDecimal.TEN, BigDecimal.TEN, 20, 5, "pcs");
        var pC = new Product("P3", "item c", "Cat", null, null, "C-04-01", make, exp, BigDecimal.TEN, BigDecimal.TEN, 20, 5, "pcs");

        var items = List.of(
                new OrderItem(1, "SO-1", "P1", "item d", 2, BigDecimal.TEN),
                new OrderItem(2, "SO-1", "P2", "item a", 2, BigDecimal.TEN),
                new OrderItem(3, "SO-1", "P3", "item c", 2, BigDecimal.TEN)
        );
        var result = WarehouseAlgorithms.optimizePickRoute(items, Map.of("P1", pD, "P2", pA, "P3", pC));

        assertEquals(3, result.stops().size());
        assertTrue(result.optimizedMeters() <= result.naiveMeters() + 1e-6);
    }

    @Test
    public void fuzzySuggestsClosestProductOnTypo() {
        var make = LocalDate.now().minusDays(5);
        var exp = LocalDate.now().plusDays(100);
        var rice = new Product("P008", "basmati rice 5kg", make, exp, 1050.0, 6);
        var milk = new Product("P001", "whole milk 1l", make, exp, 95.0, 24);

        var matches = WarehouseAlgorithms.fuzzySuggest("basmatti", List.of(milk, rice), 1);
        assertEquals(1, matches.size());
        assertEquals("P008", matches.getFirst().id());
    }
}
