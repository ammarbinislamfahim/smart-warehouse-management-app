package com.example.warehouse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;

import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.OrderItem;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class WarehouseRepositoryTest {
    private WarehouseRepository repo;

    @Before
    public void setUp() {
        Context ctx = ApplicationProvider.getApplicationContext();
        repo = new WarehouseRepository(ctx);
        repo.resetDemoData();
    }

    @Test
    public void demoSeedAndIntegrityAreValid() {
        assertEquals(3, repo.getAllWarehouses().size());
        assertEquals(4, repo.getAllSuppliers().size());
        assertEquals(15, repo.getAllProducts().size());
        assertEquals(4, repo.getAllOrders().size());
        assertTrue(repo.verifyLedgerIntegrity().valid());
    }

    @Test
    public void editingFkReferencedEntitiesPreservesLinksAndLedger() {
        int movesBefore = repo.getAllMovementsChronological().size();
        Product p007 = repo.findProduct("P007").orElseThrow();
        repo.saveProduct(new Product(
                p007.id(), "olive oil extra virgin", p007.category(),
                p007.supplierId(), p007.warehouseId(), "A-04-12",
                p007.makingDate(), p007.expiryDate(),
                p007.costPrice(), new BigDecimal("1400.00"),
                p007.quantity(), p007.reorderLevel(), p007.unit()
        ));
        assertEquals("A-04-12", repo.findProduct("P007").orElseThrow().binLocation());
        assertEquals(movesBefore, repo.getAllMovementsChronological().size());
        assertTrue(repo.verifyLedgerIntegrity().valid());

        Supplier sup1 = repo.getAllSuppliers().get(0);
        repo.saveSupplier(new Supplier(
                sup1.id(), sup1.name() + " Updated", sup1.contactName(),
                sup1.email(), sup1.phone(), sup1.address(), sup1.leadTimeDays(), sup1.notes()
        ));
        assertEquals(sup1.id(), repo.findProduct("P001").orElseThrow().supplierId());

        WarehouseLocation wh1 = repo.getAllWarehouses().get(0);
        repo.saveWarehouse(new WarehouseLocation(
                wh1.id(), wh1.name() + " Hub", wh1.address(),
                wh1.managerName(), wh1.capacity() + 500, wh1.active()
        ));
        assertEquals("WH-DHAKA", repo.findProduct("P007").orElseThrow().warehouseId());
    }

    @Test
    public void insufficientDispatchRollsBackAtomicallyAndExpiredCheckDetectsExpired() {
        Product p007 = repo.findProduct("P007").orElseThrow();
        int movesBefore = repo.getAllMovementsChronological().size();

        Order oversized = new Order(
                "SO-FAIL-1", OrderType.DISPATCH, "Test Customer", null, "WH-DHAKA",
                OrderStatus.PENDING, LocalDate.now(), LocalDate.now().plusDays(1), "Too large",
                Collections.singletonList(new OrderItem("P007", p007.name(), p007.quantity() + 100, p007.price()))
        );
        repo.saveOrder(oversized);

        boolean threw = false;
        try {
            repo.fulfillOrder("SO-FAIL-1", "Test");
        } catch (IllegalArgumentException expected) {
            threw = true;
        }
        assertTrue(threw);
        assertEquals(p007.quantity(), repo.findProduct("P007").orElseThrow().quantity());
        assertEquals(movesBefore, repo.getAllMovementsChronological().size());
        assertTrue(repo.verifyLedgerIntegrity().valid());

        Order expiredOrder = new Order(
                "SO-EXP-1", OrderType.DISPATCH, "Test Customer", null, "WH-CTG",
                OrderStatus.PENDING, LocalDate.now(), LocalDate.now().plusDays(1), "Expired item",
                Collections.singletonList(new OrderItem("P001", "whole milk 1l", 1, new BigDecimal("95.00")))
        );
        assertFalse(repo.expiredSkusInOrder(expiredOrder).isEmpty());
    }
}
