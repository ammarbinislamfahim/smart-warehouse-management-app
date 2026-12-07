package model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import model.StockMovement.MovementType;
import model.StockMovementModel.IntegrityReport;
import model.WarehouseSimulation.CopilotIntent;
import org.junit.Test;

public class WarehouseSimulationTest {

    @Test
    public void monteCarloStressIncreasesStockoutRisk() {
        var p = new Product("P008", "basmati rice 5kg", "Dry Goods", "SUP-04", "WH-DHAKA", "A-01-03",
                LocalDate.now().minusDays(20), LocalDate.now().plusDays(120),
                new BigDecimal("820"), new BigDecimal("1050"), 12, 15, "bag");

        var m1 = new StockMovement(1, "P008", "basmati rice 5kg", "WH-DHAKA",
                MovementType.DISPATCH, -14, 26, 12, "SO-1", "Store", "Ops", null, "0", "h1");

        var calm = WarehouseSimulation.simulateForecast(p, List.of(m1), 5, 0.0, 0, 30, 600, 99L);
        var crisis = WarehouseSimulation.simulateForecast(p, List.of(m1), 5, 0.8, 7, 30, 600, 99L);

        assertEquals(31, calm.bands().size());
        assertTrue(crisis.stockoutProbabilityPct() >= calm.stockoutProbabilityPct());
        assertTrue(crisis.revenueAtRiskTk().compareTo(calm.revenueAtRiskTk()) >= 0);
    }

    @Test
    public void anomalyDetectorFlagsIntegrityMarginAndDispatchSpikes() {
        var badPrice = new Product("P1", "item a", "General", null, "WH-1", "A-01-01",
                LocalDate.now().minusDays(5), LocalDate.now().plusDays(100),
                new BigDecimal("500"), new BigDecimal("400"), 10, 5, "pcs");

        var d1 = new StockMovement(1, "P1", "item a", "WH-1", MovementType.DISPATCH, -5, 50, 45, "S1", "", "Op", null, "0", "a");
        var d2 = new StockMovement(2, "P1", "item a", "WH-1", MovementType.DISPATCH, -4, 45, 41, "S2", "", "Op", null, "a", "b");
        var d3 = new StockMovement(3, "P1", "item a", "WH-1", MovementType.DISPATCH, -6, 41, 35, "S3", "", "Op", null, "b", "c");
        var spike = new StockMovement(4, "P1", "item a", "WH-1", MovementType.DISPATCH, -30, 35, 5, "S4", "", "Op", null, "c", "d");

        var broken = new IntegrityReport(false, 4, 4L, "Tamper detected at #4");
        var alerts = WarehouseSimulation.detectAnomalies(List.of(badPrice), List.of(d1, d2, d3, spike), broken);

        assertTrue(alerts.stream().anyMatch(a -> "Ledger Integrity".equals(a.category())));
        assertTrue(alerts.stream().anyMatch(a -> "Negative Margin".equals(a.category())));
        assertTrue(alerts.stream().anyMatch(a -> "Dispatch Spike".equals(a.category())));
    }

    @Test
    public void copilotParsesNaturalLanguageCommands() {
        var p = new Product("P011", "sylhet coffee 1kg", "Beverages", "SUP-03", "WH-DHAKA", "A-05-02",
                LocalDate.now().minusDays(10), LocalDate.now().plusDays(200),
                new BigDecimal("890"), new BigDecimal("1280"), 52, 15, "bag");
        var exp = new Product("P001", "whole milk 1l", "Dairy", "SUP-01", "WH-CTG", "C-01-02",
                LocalDate.now().minusDays(40), LocalDate.now().minusDays(2),
                new BigDecimal("72"), new BigDecimal("95"), 20, 15, "carton");
        var wh = new WarehouseLocation("WH-CTG", "Chattogram Cold Annex", "Port Rd", "Tariq", 1800, true);

        var move = WarehouseSimulation.parseCopilotCommand("dispatch 5 of P011", List.of(p, exp), List.of(wh), List.of());
        assertEquals(CopilotIntent.STOCK_MOVE, move.intent());
        assertEquals(MovementType.DISPATCH, move.movementType());
        assertEquals(Integer.valueOf(5), move.quantity());
        assertEquals("P011", move.productId());

        var dp = WarehouseSimulation.parseCopilotCommand("restock budget 35000", List.of(p, exp), List.of(wh), List.of());
        assertEquals(CopilotIntent.DP_RESTOCK, dp.intent());
        assertEquals(new BigDecimal("35000"), dp.budget());

        var query = WarehouseSimulation.parseCopilotCommand("expired in WH-CTG", List.of(p, exp), List.of(wh), List.of());
        assertEquals(CopilotIntent.QUERY_PRODUCTS, query.intent());
        assertEquals(1, query.matchedProducts().size());
        assertEquals("P001", query.matchedProducts().getFirst().id());

        var verify = WarehouseSimulation.parseCopilotCommand("verify ledger integrity", List.of(p), List.of(wh), List.of());
        assertEquals(CopilotIntent.VERIFY_INTEGRITY, verify.intent());
    }

    @Test
    public void httpServerParsesFormAndJsonPayloads() {
        var json = WarehouseHttpServer.parsePayload("{\"sku\":\"P008\",\"type\":\"RECEIPT\",\"qty\":\"10\"}");
        assertEquals("P008", json.get("sku"));
        assertEquals("RECEIPT", json.get("type"));
        assertEquals("10", json.get("qty"));

        var form = WarehouseHttpServer.parsePayload("sku=P011&type=DISPATCH&qty=4&ref=SCAN-1");
        assertEquals("P011", form.get("sku"));
        assertEquals("DISPATCH", form.get("type"));
        assertEquals("4", form.get("qty"));
        assertFalse(form.isEmpty());
    }
}
