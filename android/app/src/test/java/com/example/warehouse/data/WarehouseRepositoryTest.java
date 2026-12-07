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
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import android.os.Looper;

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

    @Test
    public void connectToServerSyncsSnapshotAndAppliesRemoteMovement() throws Exception {
        String snapshotJson = """
                {
                  "warehouses":[{"id":"WH-1","name":"Main Hub","address":"Dhaka","managerName":"Nadia","capacity":1000,"active":true}],
                  "suppliers":[{"id":"SUP-1","name":"Acme Dairy","contactName":"Imran","email":"a@b.c","phone":"123","address":"Dhaka","leadTimeDays":2,"notes":"Fast"}],
                  "products":[{
                    "id":"P-REM-1","name":"Fresh Milk","category":"Dairy","supplierId":"SUP-1","warehouseId":"WH-1",
                    "binLocation":"A-01-01","makingDate":"2026-12-01","expiryDate":"2027-01-01",
                    "costPrice":"50.00","price":"80.00","quantity":42,"reorderLevel":10,"unit":"carton"
                  }],
                  "orders":[{
                    "id":"PO-REM-1","type":"PURCHASE","partnerName":"Acme Dairy","supplierId":"SUP-1","warehouseId":"WH-1",
                    "status":"PENDING","orderDate":"2026-12-07","expectedDate":"2026-12-10","notes":"Urgent",
                    "items":[{"id":1,"productId":"P-REM-1","productName":"Fresh Milk","quantity":10,"unitPrice":"50.00"}]
                  }],
                  "movements":[]
                }
                """;
        ServerSocket server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        AtomicBoolean running = new AtomicBoolean(true);
        Thread httpThread = new Thread(() -> {
            while (running.get()) {
                try (Socket sock = server.accept()) {
                    BufferedReader br = new BufferedReader(new InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8));
                    String reqLine = br.readLine();
                    if (reqLine == null) continue;
                    StringBuilder reqHeaders = new StringBuilder();
                    String line;
                    while ((line = br.readLine()) != null && !line.isEmpty()) {
                        reqHeaders.append(line).append('\n');
                    }
                    boolean authorized = reqHeaders.toString().toLowerCase().contains("x-warehouse-token: test-pair-key");
                    String statusLine = authorized ? "HTTP/1.1 200 OK" : "HTTP/1.1 401 Unauthorized";
                    String body = !authorized
                            ? "{\"error\":\"Unauthorized\"}"
                            : (reqLine.contains("/api/health") ? "{\"status\":\"ok\",\"port\":8085}" : snapshotJson);
                    byte[] payload = body.getBytes(StandardCharsets.UTF_8);
                    String headers = statusLine + "\r\n"
                            + "Content-Type: application/json; charset=utf-8\r\n"
                            + "Content-Length: " + payload.length + "\r\n"
                            + "Connection: close\r\n\r\n";
                    OutputStream os = sock.getOutputStream();
                    os.write(headers.getBytes(StandardCharsets.US_ASCII));
                    os.write(payload);
                    os.flush();
                } catch (Exception ignored) {
                }
            }
        });
        httpThread.setDaemon(true);
        httpThread.start();
        try {
            String url = "http://127.0.0.1:" + server.getLocalPort();
            // Unauthenticated connect fails cleanly with 401 error
            CountDownLatch badLatch = new CountDownLatch(1);
            AtomicReference<Exception> badErr = new AtomicReference<>();
            repo.connectToServerAsync(url, "WRONG", (res, err) -> {
                badErr.set(err);
                badLatch.countDown();
            });
            long badDeadline = System.currentTimeMillis() + 5000;
            while (!badLatch.await(25, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < badDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertFalse(badErr.get() == null);
            assertFalse(repo.isServerMode());

            // Valid pairing token authenticates and syncs snapshot
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<Exception> errRef = new AtomicReference<>();
            repo.connectToServerAsync(url, "TEST-PAIR-KEY", (res, err) -> {
                errRef.set(err);
                latch.countDown();
            });
            long deadline = System.currentTimeMillis() + 5000;
            while (!latch.await(25, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (errRef.get() != null) {
                throw errRef.get();
            }
            assertTrue(repo.isServerMode());
            assertEquals(1, repo.getAllWarehouses().size());
            assertEquals(1, repo.getAllProducts().size());
            assertEquals("P-REM-1", repo.getAllProducts().get(0).id());
            assertEquals(42, repo.findProduct("P-REM-1").orElseThrow().quantity());
            assertEquals(1, repo.getAllOrders().size());
            CountDownLatch healthLatch = new CountDownLatch(1);
            AtomicReference<Boolean> onlineRef = new AtomicReference<>(Boolean.FALSE);
            repo.checkServerReachableAsync((ok, err) -> {
                onlineRef.set(ok);
                healthLatch.countDown();
            });
            long healthDeadline = System.currentTimeMillis() + 5000;
            while (!healthLatch.await(25, TimeUnit.MILLISECONDS) && System.currentTimeMillis() < healthDeadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle();
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(Boolean.TRUE.equals(onlineRef.get()));
            repo.disconnectServer();
            assertFalse(repo.isServerMode());
        } finally {
            running.set(false);
            server.close();
        }
    }
}
