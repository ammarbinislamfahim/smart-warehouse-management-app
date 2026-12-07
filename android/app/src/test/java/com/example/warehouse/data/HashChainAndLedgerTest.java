package com.example.warehouse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

import com.example.warehouse.model.StockMovement;
import com.example.warehouse.model.StockMovement.MovementType;

public class HashChainAndLedgerTest {

    @Test
    public void computeEntryHashMatchesDesktopSha256Payload() throws Exception {
        assertEquals("0".repeat(64), HashChain.GENESIS_HASH);
        String actual = HashChain.computeEntryHash(
                HashChain.GENESIS_HASH, "P011", MovementType.RECEIPT,
                67, 0, 67, "PO-2026-094", "Initial batch intake", "Nadia Rahman");

        byte[] digest = MessageDigest.getInstance("SHA-256").digest(
                ("0".repeat(64) + "|P011|RECEIPT|67|0|67|PO-2026-094|Initial batch intake|Nadia Rahman")
                        .getBytes(StandardCharsets.UTF_8));
        StringBuilder expected = new StringBuilder();
        for (byte b : digest) {
            expected.append(String.format("%02x", b & 0xff));
        }

        assertEquals(64, actual.length());
        assertEquals(expected.toString(), actual);
    }

    @Test
    public void verifyChainDetectsTamperingAndBrokenPrevHash() {
        String h1 = HashChain.computeEntryHash(
                HashChain.GENESIS_HASH, "P011", MovementType.RECEIPT,
                67, 0, 67, "PO-1", "Intake", "Nadia");
        String h2 = HashChain.computeEntryHash(
                h1, "P011", MovementType.DISPATCH,
                -15, 67, 52, "SO-1", "Dispatch", "Nadia");

        var m1 = new StockMovement(1, "P011", "coffee", "WH-DHAKA", MovementType.RECEIPT,
                67, 0, 67, "PO-1", "Intake", "Nadia", LocalDateTime.now(), HashChain.GENESIS_HASH, h1);
        var m2 = new StockMovement(2, "P011", "coffee", "WH-DHAKA", MovementType.DISPATCH,
                -15, 67, 52, "SO-1", "Dispatch", "Nadia", LocalDateTime.now(), h1, h2);

        assertTrue(HashChain.verifyChain(Collections.emptyList()).valid());
        assertTrue(HashChain.verifyChain(Arrays.asList(m1, m2)).valid());

        var tamperedDelta = new StockMovement(2, "P011", "coffee", "WH-DHAKA", MovementType.DISPATCH,
                -99, 67, 52, "SO-1", "Dispatch", "Nadia", LocalDateTime.now(), h1, h2);
        var reportTamper = HashChain.verifyChain(Arrays.asList(m1, tamperedDelta));
        assertFalse(reportTamper.valid());
        assertEquals(2L, reportTamper.brokenAtId());

        var brokenLink = new StockMovement(2, "P011", "coffee", "WH-DHAKA", MovementType.DISPATCH,
                -15, 67, 52, "SO-1", "Dispatch", "Nadia", LocalDateTime.now(), "f".repeat(64), h2);
        var reportLink = HashChain.verifyChain(Arrays.asList(m1, brokenLink));
        assertFalse(reportLink.valid());
        assertEquals(2L, reportLink.brokenAtId());
    }

    @Test
    public void computeSignedDeltaEnforcesMovementTypeRules() {
        assertEquals(10, HashChain.computeSignedDelta(MovementType.RECEIPT, 10));
        assertEquals(5, HashChain.computeSignedDelta(MovementType.RETURN, 5));
        assertEquals(-4, HashChain.computeSignedDelta(MovementType.DISPATCH, 4));
        assertEquals(-12, HashChain.computeSignedDelta(MovementType.EXPIRED_WRITEOFF, 12));
        assertEquals(-3, HashChain.computeSignedDelta(MovementType.ADJUSTMENT, -3));
        assertEquals(7, HashChain.computeSignedDelta(MovementType.ADJUSTMENT, 7));
        assertEquals(0, HashChain.computeSignedDelta(MovementType.TRANSFER, 0));

        try {
            HashChain.computeSignedDelta(MovementType.DISPATCH, 0);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
        try {
            HashChain.computeSignedDelta(MovementType.ADJUSTMENT, 0);
            fail("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            // expected
        }
    }
}
