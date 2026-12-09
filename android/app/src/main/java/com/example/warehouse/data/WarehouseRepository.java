package com.example.warehouse.data;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import android.os.Handler;
import android.os.Looper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.example.warehouse.model.AutoPilotEngine;
import com.example.warehouse.model.AutoPilotEngine.AutoPilotReport;
import com.example.warehouse.model.IntegrityReport;
import com.example.warehouse.model.Order;
import com.example.warehouse.model.Order.OrderStatus;
import com.example.warehouse.model.Order.OrderType;
import com.example.warehouse.model.OrderItem;
import com.example.warehouse.model.Product;
import com.example.warehouse.model.StockMovement;
import com.example.warehouse.model.StockMovement.MovementType;
import com.example.warehouse.model.Supplier;
import com.example.warehouse.model.WarehouseLocation;

/**
 * Transactional SQLite repository for Android standalone warehouse operations.
 */
public class WarehouseRepository implements AutoPilotEngine.WarehouseOps {
    public interface SyncCallback<T> {
        void onComplete(T result, Exception error);
    }

    @FunctionalInterface
    private interface ThrowingTask<T> {
        T run() throws Exception;
    }

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor();
    private final WarehouseDbHelper helper;
    private final RemoteWarehouseClient remote;
    private final LocalAuth localAuth;
    private final Outbox outbox;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile String lastSyncNote = "Not synced yet";

    public WarehouseRepository(Context context) {
        this.helper = new WarehouseDbHelper(context);
        this.remote = new RemoteWarehouseClient(context);
        this.localAuth = new LocalAuth(context);
        this.outbox = new Outbox(helper);
    }

    // ---------- Signing in ----------

    /** True once somebody has signed in on this phone, online or from the cache. */
    public boolean isSignedIn() {
        return localAuth.cachedProfile() != null;
    }

    public LocalAuth.Profile signedInUser() {
        LocalAuth.Profile fromSession = remote.sessionProfile();
        return fromSession != null ? fromSession : localAuth.cachedProfile();
    }

    /** The name this phone writes into the stock ledger. */
    public String operatorName() {
        LocalAuth.Profile user = signedInUser();
        return user == null ? "Android-Ops" : user.displayName();
    }

    /** True when we have a session the server will accept, not just a cached login. */
    public boolean hasServerSession() {
        return remote.hasSessionToken();
    }

    /**
     * Signs in. Looks for a server first; if one answers, the username and
     * password go to it and the result is cached so the next sign-in also works
     * offline. With no server reachable, the cached hash is used instead and the
     * phone starts in offline mode with its queue intact.
     *
     * The callback gets a short description of how the sign-in was done.
     */
    public void signInAsync(String username, String password, SyncCallback<String> callback) {
        IO_EXECUTOR.execute(() -> {
            ServerLocator.Endpoint found = ServerLocator.discover(remote);
            if (found != null) {
                try {
                    LocalAuth.Profile profile = remote.login(found.url(), username, password);
                    localAuth.rememberForOffline(profile.username(), profile.fullName(),
                            profile.role(), password);
                    remote.setAutoConnectEnabled(true);
                    try {
                        drainAndRefresh();
                    } catch (Exception syncProblem) {
                        // Signed in; the data catch-up can wait for the next sync.
                        lastSyncNote = "Signed in, sync pending: " + describe(syncProblem);
                    }
                    postResult(callback, "Signed in on " + found.source(), null);
                    return;
                } catch (IllegalArgumentException refused) {
                    // The server itself said no, so the cached password is no help.
                    postResult(callback, null, refused);
                    return;
                } catch (Exception offlineish) {
                    // Reached the server a moment ago but cannot now: fall through.
                    lastSyncNote = "Could not reach the server: " + describe(offlineish);
                }
            }

            LocalAuth.Profile cached = localAuth.verifyOffline(username, password);
            if (cached == null) {
                postResult(callback, null, new IllegalArgumentException(
                        localAuth.hasOfflineCredentials()
                                ? "No connection, and that is not the password this phone remembers"
                                : "No server reachable. The first sign-in on this phone needs a connection."));
                return;
            }
            remote.clearSession();
            lastSyncNote = "Signed in offline - changes will upload when a server is back";
            postResult(callback, "Signed in offline", null);
        });
    }

    /** Signs out and forgets the cached password, so the next sign-in needs a server. */
    public void signOutAsync(SyncCallback<Void> callback) {
        IO_EXECUTOR.execute(() -> {
            remote.logout();
            localAuth.clear();
            remote.setAutoConnectEnabled(false);
            lastSyncNote = "Signed out";
            postResult(callback, null, null);
        });
    }

    /**
     * Called when the server rejects our token: the session expired or an
     * administrator disabled the account. Queued work is kept, because it still
     * belongs to this phone and uploads after the next successful sign-in.
     */
    private void handleExpiredSession() {
        remote.clearSession();
        localAuth.clear();
        lastSyncNote = "Signed out by the server - please sign in again";
    }

    public boolean isServerMode() {
        return remote.isServerEnabled() && !remote.getServerUrl().isEmpty();
    }

    public String getServerUrl() {
        return remote.getServerUrl();
    }

    public String getServerToken() {
        return remote.getServerToken();
    }

    /** How many writes are still waiting to reach the server. */
    public int pendingSyncCount() {
        return outbox.count();
    }

    /** Short description of the last sync attempt, for the status line. */
    public String lastSyncNote() {
        return lastSyncNote;
    }

    public boolean isAutoConnectEnabled() {
        return remote.isAutoConnectEnabled();
    }

    /** "Work offline": stops auto-connect until the user asks to reconnect. */
    public void disconnectServer() {
        remote.setServerConfig(remote.getServerUrl(), remote.getServerToken(), false);
        remote.setAutoConnectEnabled(false);
        lastSyncNote = "Working offline by choice";
    }

    /**
     * Looks for a server and syncs, with no input from the user. Called when the
     * app starts and again whenever the network comes back.
     *
     * The callback receives where we connected ("central cloud server"), or null
     * if nothing was found, which is not an error: the app just stays offline.
     */
    public void autoConnectAsync(SyncCallback<String> callback) {
        if (!remote.isAutoConnectEnabled()) {
            postResult(callback, null, null);
            return;
        }
        IO_EXECUTOR.execute(() -> {
            try {
                ServerLocator.Endpoint found = ServerLocator.discover(remote);
                if (found == null) {
                    remote.setServerConfig(remote.getServerUrl(), remote.getServerToken(), false);
                    lastSyncNote = "No server reachable - working offline";
                    postResult(callback, null, null);
                    return;
                }
                // Found a server, but it only answers for a signed-in user.
                if (!remote.hasSessionToken()) {
                    remote.setServerConfig(found.url(), "", false);
                    lastSyncNote = "Found " + found.source() + " - sign in to sync";
                    postResult(callback, null, null);
                    return;
                }
                remote.setServerConfig(found.url(), remote.getServerToken(), true);
                drainAndRefresh();
                postResult(callback, found.source(), null);
            } catch (RemoteWarehouseClient.SessionExpiredException expired) {
                handleExpiredSession();
                postResult(callback, null, expired);
            } catch (Exception e) {
                lastSyncNote = "Sync failed: " + describe(e);
                postResult(callback, null, e);
            }
        });
    }

    /**
     * Points the phone at a server address typed in by hand or read from a QR
     * code. No credential is involved: the signed-in session is what opens the
     * data, so this only checks the address answers and then syncs.
     */
    public void connectToServerAsync(String baseUrl, SyncCallback<String> callback) {
        IO_EXECUTOR.execute(() -> {
            try {
                String normalized = baseUrl == null ? "" : baseUrl.trim();
                while (normalized.endsWith("/")) {
                    normalized = normalized.substring(0, normalized.length() - 1);
                }
                if (!RemoteWarehouseClient.isServerThere(normalized)) {
                    throw new IllegalArgumentException("No warehouse server answered at " + normalized);
                }
                boolean signedIn = remote.hasSessionToken();
                remote.setServerConfig(normalized, remote.getServerToken(), signedIn);
                remote.setAutoConnectEnabled(true);
                if (!signedIn) {
                    postResult(callback, "Server found at " + normalized + " - sign in to sync", null);
                    return;
                }
                drainAndRefresh();
                postResult(callback, "Connected to " + normalized + " · " + lastSyncNote, null);
            } catch (RemoteWarehouseClient.SessionExpiredException expired) {
                handleExpiredSession();
                postResult(callback, null, expired);
            } catch (Exception e) {
                postResult(callback, null, e);
            }
        });
    }

    public void syncFromServerAsync(SyncCallback<Boolean> callback) {
        if (!isServerMode()) {
            postResult(callback, Boolean.FALSE, null);
            return;
        }
        IO_EXECUTOR.execute(() -> {
            try {
                drainAndRefresh();
                postResult(callback, Boolean.TRUE, null);
            } catch (RemoteWarehouseClient.SessionExpiredException expired) {
                handleExpiredSession();
                postResult(callback, Boolean.FALSE, expired);
            } catch (Exception e) {
                lastSyncNote = "Sync failed: " + describe(e);
                postResult(callback, Boolean.FALSE, e);
            }
        });
    }

    public void checkServerReachableAsync(SyncCallback<Boolean> callback) {
        if (!isServerMode()) {
            postResult(callback, Boolean.FALSE, null);
            return;
        }
        String url = getServerUrl();
        IO_EXECUTOR.execute(() -> {
            try {
                remote.checkHealth(url);
                postResult(callback, Boolean.TRUE, null);
            } catch (Exception e) {
                postResult(callback, Boolean.FALSE, e);
            }
        });
    }

    // ---------- Writes ----------
    // Each one saves locally first, then queues the change for the server.

    public void saveProductAsync(Product p, boolean createOnly, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_PRODUCT_SAVE,
                () -> RemoteWarehouseClient.productPayload(p, createOnly),
                () -> {
                    if (createOnly && productExists(p.id())) {
                        throw new IllegalArgumentException("SKU '" + p.id() + "' already exists");
                    }
                    saveProduct(p);
                    return null;
                }, cb);
    }

    public void deleteProductAsync(String id, SyncCallback<Boolean> cb) {
        runWrite(RemoteWarehouseClient.OP_PRODUCT_DELETE,
                () -> RemoteWarehouseClient.idPayload(id),
                () -> deleteProduct(id), cb);
    }

    public void transferWarehouseAsync(String productId, String targetWarehouseId, String reason,
                                       String operator, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_PRODUCT_TRANSFER,
                () -> RemoteWarehouseClient.transferPayload(productId, targetWarehouseId, reason, operator),
                () -> {
                    transferWarehouse(productId, targetWarehouseId, reason, operator);
                    return null;
                }, cb);
    }

    public void saveOrderAsync(Order order, boolean createOnly, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_ORDER_SAVE,
                () -> RemoteWarehouseClient.orderPayload(order, createOnly),
                () -> {
                    if (createOnly && orderExists(order.id())) {
                        throw new IllegalArgumentException("Order ID '" + order.id() + "' already exists");
                    }
                    saveOrder(order);
                    return null;
                }, cb);
    }

    public void fulfillOrderAsync(String orderId, String operator, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_ORDER_FULFILL,
                () -> RemoteWarehouseClient.fulfillPayload(orderId, operator),
                () -> {
                    fulfillOrder(orderId, operator);
                    return null;
                }, cb);
    }

    public void cancelOrderAsync(String orderId, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_ORDER_CANCEL,
                () -> RemoteWarehouseClient.idPayload(orderId),
                () -> {
                    cancelOrder(orderId);
                    return null;
                }, cb);
    }

    public void recordMovementAsync(String productId, MovementType type, int amount, String referenceNo,
                                    String reason, String operator, SyncCallback<StockMovement> cb) {
        runWrite(RemoteWarehouseClient.OP_MOVEMENT_RECORD,
                () -> RemoteWarehouseClient.movementPayload(productId, type, amount, referenceNo, reason, operator),
                () -> recordMovement(productId, type, amount, referenceNo, reason, operator), cb);
    }

    public void saveSupplierAsync(Supplier s, boolean createOnly, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_SUPPLIER_SAVE,
                () -> RemoteWarehouseClient.supplierPayload(s, createOnly),
                () -> {
                    if (createOnly && supplierExists(s.id())) {
                        throw new IllegalArgumentException("Supplier ID '" + s.id() + "' already exists");
                    }
                    saveSupplier(s);
                    return null;
                }, cb);
    }

    public void deleteSupplierAsync(String id, SyncCallback<Boolean> cb) {
        runWrite(RemoteWarehouseClient.OP_SUPPLIER_DELETE,
                () -> RemoteWarehouseClient.idPayload(id),
                () -> deleteSupplier(id), cb);
    }

    public void saveWarehouseAsync(WarehouseLocation w, boolean createOnly, SyncCallback<Void> cb) {
        runWrite(RemoteWarehouseClient.OP_WAREHOUSE_SAVE,
                () -> RemoteWarehouseClient.warehousePayload(w, createOnly),
                () -> {
                    if (createOnly && warehouseExists(w.id())) {
                        throw new IllegalArgumentException("Warehouse ID '" + w.id() + "' already exists");
                    }
                    saveWarehouse(w);
                    return null;
                }, cb);
    }

    public void deleteWarehouseAsync(String id, SyncCallback<Boolean> cb) {
        runWrite(RemoteWarehouseClient.OP_WAREHOUSE_DELETE,
                () -> RemoteWarehouseClient.idPayload(id),
                () -> deleteWarehouse(id), cb);
    }

    /**
     * Autopilot needs a connection. It plans across the whole warehouse and
     * raises purchase orders, so replaying it later could order stock twice.
     */
    public void runAutoPilotAsync(boolean executeAutoPo, boolean quarantineExpired, SyncCallback<AutoPilotReport> cb) {
        IO_EXECUTOR.execute(() -> {
            try {
                if (!isServerMode()) {
                    throw new IllegalStateException(
                            "Autopilot needs a connection to the central server. Sync first, then try again.");
                }
                AutoPilotReport report = remote.runAutoPilot(executeAutoPo, quarantineExpired);
                drainAndRefresh();
                postResult(cb, report, null);
            } catch (Exception e) {
                postResult(cb, null, e);
            }
        });
    }

    @FunctionalInterface
    private interface PayloadBuilder {
        org.json.JSONObject build() throws Exception;
    }

    /**
     * Saves the change on this phone, then queues it for the server.
     *
     * The local write runs first because that is what validates the change and
     * what the user sees. Only a real validation problem fails the write; a
     * missing network never does, which is the whole point of the queue.
     */
    private <T> void runWrite(String opKind, PayloadBuilder payload,
                              ThrowingTask<T> localTask, SyncCallback<T> cb) {
        IO_EXECUTOR.execute(() -> {
            T result;
            try {
                result = localTask.run();
                outbox.enqueue(opKind, payload.build());
            } catch (Exception e) {
                postResult(cb, null, e);
                return;
            }
            // The write already succeeded; tell the caller before touching the network.
            postResult(cb, result, null);
            try {
                if (isServerMode()) {
                    drainAndRefresh();
                }
            } catch (RemoteWarehouseClient.SessionExpiredException expired) {
                // The change stays queued; it uploads after the next sign-in.
                handleExpiredSession();
            } catch (Exception e) {
                lastSyncNote = "Queued - will retry (" + describe(e) + ")";
            }
        });
    }

    // ---------- Sync engine ----------

    /**
     * Pushes everything queued, then refreshes from the server.
     *
     * The order matters. replaceAllFromSnapshot wipes the local tables, so
     * pulling while writes are still queued would throw away changes the server
     * has never seen. If the queue does not fully drain, the local data is left
     * exactly as it is.
     */
    private void drainAndRefresh() throws Exception {
        flushOutbox();
        int stillQueued = outbox.count();
        if (stillQueued > 0) {
            lastSyncNote = stillQueued + " change(s) still waiting to upload";
            return;
        }
        helper.replaceAllFromSnapshot(remote.fetchSnapshot());
        lastSyncNote = "Up to date";
    }

    /** Replays queued ops oldest first, in batches. */
    private void flushOutbox() throws Exception {
        while (true) {
            List<Outbox.Entry> batch = outbox.pending(25);
            if (batch.isEmpty()) {
                return;
            }
            RemoteWarehouseClient.PushResult result = remote.pushOps(batch);

            // Applied ops are done. Rejected ones the server will never accept,
            // so keeping them would block the queue forever.
            outbox.removeAll(result.applied());
            outbox.removeAll(result.rejected());

            if (!result.rejected().isEmpty()) {
                lastSyncNote = result.rejected().size() + " change(s) refused: "
                        + String.join("; ", result.rejectReasons());
            }
            if (result.applied().isEmpty() && result.rejected().isEmpty()) {
                // Nothing moved, so stop rather than loop on the same batch.
                for (Outbox.Entry e : batch) {
                    outbox.recordAttempt(e.opId());
                }
                return;
            }
        }
    }

    private static String describe(Exception e) {
        String msg = e.getMessage();
        return (msg == null || msg.isBlank()) ? e.getClass().getSimpleName() : msg;
    }

    private <T> void postResult(SyncCallback<T> cb, T result, Exception error) {
        if (cb == null) return;
        mainHandler.post(() -> cb.onComplete(result, error));
    }

    public void resetDemoData() {
        helper.resetDemoData();
    }

    // ---------- Products ----------

    @Override
    public List<Product> getAllProducts() {
        var list = new ArrayList<Product>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT * FROM products ORDER BY expiry_date ASC, id ASC", null)) {
            while (c.moveToNext()) {
                list.add(mapProduct(c));
            }
        }
        return list;
    }

    public List<Product> searchProducts(String query, String filterMode) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        var all = getAllProducts();
        var filtered = new ArrayList<Product>();
        for (var p : all) {
            boolean matchesQuery = q.isEmpty()
                    || p.id().toLowerCase(Locale.US).contains(q)
                    || p.name().toLowerCase(Locale.US).contains(q)
                    || p.category().toLowerCase(Locale.US).contains(q)
                    || p.binLocation().toLowerCase(Locale.US).contains(q);
            if (!matchesQuery) continue;
            if ("LOW".equals(filterMode) && !p.isLowStock()) continue;
            if ("EXPIRING".equals(filterMode) && !p.isExpiringSoon()) continue;
            if ("EXPIRED".equals(filterMode) && !p.isExpired()) continue;
            filtered.add(p);
        }
        return filtered;
    }

    public Optional<Product> findProduct(String id) {
        if (id == null) return Optional.empty();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT * FROM products WHERE id = ?", new String[]{id.trim()})) {
            return c.moveToFirst() ? Optional.of(mapProduct(c)) : Optional.empty();
        }
    }

    public boolean productExists(String id) {
        return findProduct(id).isPresent();
    }

    public void saveProduct(Product p) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", p.name());
        cv.put("category", p.category());
        if (p.supplierId() == null) cv.putNull("supplier_id"); else cv.put("supplier_id", p.supplierId());
        if (p.warehouseId() == null) cv.putNull("warehouse_id"); else cv.put("warehouse_id", p.warehouseId());
        cv.put("bin_location", p.binLocation());
        cv.put("making_date", p.makingDate().toString());
        cv.put("expiry_date", p.expiryDate().toString());
        cv.put("cost_price", p.costPrice().toPlainString());
        cv.put("price", p.price().toPlainString());
        cv.put("quantity", p.quantity());
        cv.put("reorder_level", p.reorderLevel());
        cv.put("unit", p.unit());

        db.beginTransaction();
        try {
            int updated = db.update("products", cv, "id = ?", new String[]{p.id()});
            if (updated == 0) {
                cv.put("id", p.id());
                db.insertOrThrow("products", null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteProduct(String id) {
        SQLiteDatabase db = helper.getWritableDatabase();
        try {
            return db.delete("products", "id = ?", new String[]{id}) > 0;
        } catch (SQLiteConstraintException e) {
            throw new IllegalArgumentException("Cannot delete SKU referenced by an existing order");
        }
    }

    public void transferWarehouse(String productId, String targetWarehouseId, String reason, String operator) {
        if (targetWarehouseId == null || targetWarehouseId.trim().isEmpty()) {
            throw new IllegalArgumentException("Select a destination warehouse");
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            String currentWh;
            try (Cursor c = db.rawQuery("SELECT warehouse_id FROM products WHERE id = ?", new String[]{productId})) {
                if (!c.moveToFirst()) {
                    throw new IllegalArgumentException("Product not found: " + productId);
                }
                currentWh = c.isNull(0) ? null : c.getString(0);
            }
            if (targetWarehouseId.equals(currentWh)) {
                throw new IllegalArgumentException(productId + " is already stored in " + targetWarehouseId);
            }
            ContentValues upd = new ContentValues();
            upd.put("warehouse_id", targetWarehouseId);
            db.update("products", upd, "id = ?", new String[]{productId});
            String note = (currentWh == null ? "Unassigned" : currentWh) + " -> " + targetWarehouseId
                    + (reason == null || reason.trim().isEmpty() ? "" : " (" + reason.trim() + ")");
            applyStockChangeTx(db, productId, MovementType.TRANSFER, 0, "TRF-" + targetWarehouseId, note, operator);
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------- Stock Ledger ----------

    @Override
    public List<StockMovement> getAllMovementsChronological() {
        return queryMovements("SELECT m.*, COALESCE(p.name, '') AS product_name FROM stock_movements m "
                + "LEFT JOIN products p ON p.id = m.product_id ORDER BY m.id ASC", null);
    }

    public List<StockMovement> getRecentMovements(int limit) {
        return queryMovements("SELECT m.*, COALESCE(p.name, '') AS product_name FROM stock_movements m "
                + "LEFT JOIN products p ON p.id = m.product_id ORDER BY m.id DESC LIMIT ?",
                new String[]{String.valueOf(Math.max(1, limit))});
    }

    public List<StockMovement> searchMovements(String query, MovementType typeFilter) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        var all = getRecentMovements(500);
        var result = new ArrayList<StockMovement>();
        for (var m : all) {
            if (typeFilter != null && m.type() != typeFilter) continue;
            if (!q.isEmpty()
                    && !m.productId().toLowerCase(Locale.US).contains(q)
                    && !m.productName().toLowerCase(Locale.US).contains(q)
                    && !m.referenceNo().toLowerCase(Locale.US).contains(q)
                    && !m.reason().toLowerCase(Locale.US).contains(q)) {
                continue;
            }
            result.add(m);
        }
        return result;
    }

    @Override
    public StockMovement recordMovement(
            String productId,
            MovementType type,
            int amount,
            String referenceNo,
            String reason,
            String createdBy
    ) {
        int delta = HashChain.computeSignedDelta(type, amount);
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            StockMovement saved = applyStockChangeTx(db, productId, type, delta, referenceNo, reason, createdBy);
            db.setTransactionSuccessful();
            return saved;
        } finally {
            db.endTransaction();
        }
    }

    public IntegrityReport verifyLedgerIntegrity() {
        return HashChain.verifyChain(getAllMovementsChronological());
    }

    private StockMovement applyStockChangeTx(
            SQLiteDatabase db,
            String productId,
            MovementType type,
            int delta,
            String referenceNo,
            String reason,
            String createdBy
    ) {
        int before;
        String warehouseId;
        String productName;
        try (Cursor c = db.rawQuery(
                "SELECT name, quantity, warehouse_id FROM products WHERE id = ?",
                new String[]{productId})) {
            if (!c.moveToFirst()) {
                throw new IllegalArgumentException("Product not found: " + productId);
            }
            productName = c.getString(0);
            before = c.getInt(1);
            warehouseId = c.isNull(2) ? null : c.getString(2);
        }

        int after = before + delta;
        if (after < 0) {
            throw new IllegalArgumentException(
                    "Insufficient stock for " + productId + " (available: " + before + ", requested: " + (-delta) + ")");
        }

        if (delta != 0) {
            ContentValues upd = new ContentValues();
            upd.put("quantity", after);
            db.update("products", upd, "id = ?", new String[]{productId});
        }

        String prevHash = HashChain.GENESIS_HASH;
        try (Cursor hc = db.rawQuery("SELECT entry_hash FROM stock_movements ORDER BY id DESC LIMIT 1", null)) {
            if (hc.moveToFirst()) {
                String latest = hc.getString(0);
                if (latest != null && !latest.trim().isEmpty()) {
                    prevHash = latest;
                }
            }
        }

        String cleanRef = referenceNo == null ? "" : referenceNo.trim();
        String cleanReason = reason == null ? "" : reason.trim();
        String cleanOperator = (createdBy == null || createdBy.trim().isEmpty()) ? "Operations" : createdBy.trim();
        String entryHash = HashChain.computeEntryHash(
                prevHash, productId, type, delta, before, after, cleanRef, cleanReason, cleanOperator);
        LocalDateTime now = LocalDateTime.now();

        ContentValues mv = new ContentValues();
        mv.put("product_id", productId);
        if (warehouseId == null) mv.putNull("warehouse_id"); else mv.put("warehouse_id", warehouseId);
        mv.put("movement_type", type.name());
        mv.put("quantity_delta", delta);
        mv.put("quantity_before", before);
        mv.put("quantity_after", after);
        mv.put("reference_no", cleanRef);
        mv.put("reason", cleanReason);
        mv.put("created_by", cleanOperator);
        mv.put("created_at", TS_FMT.format(now));
        mv.put("prev_hash", prevHash);
        mv.put("entry_hash", entryHash);
        long id = db.insertOrThrow("stock_movements", null, mv);

        return new StockMovement(
                id, productId, productName, warehouseId, type,
                delta, before, after, cleanRef, cleanReason, cleanOperator,
                now, prevHash, entryHash);
    }

    // ---------- Orders ----------

    @Override
    public List<Order> getAllOrders() {
        SQLiteDatabase db = helper.getReadableDatabase();
        Map<String, List<OrderItem>> itemsByOrder = loadAllOrderItems(db);
        var orders = new ArrayList<Order>();
        try (Cursor c = db.rawQuery("SELECT * FROM warehouse_orders ORDER BY order_date DESC, id DESC", null)) {
            while (c.moveToNext()) {
                String id = c.getString(c.getColumnIndexOrThrow("id"));
                List<OrderItem> rowItems = itemsByOrder.get(id);
                orders.add(new Order(
                        id,
                        OrderType.fromString(c.getString(c.getColumnIndexOrThrow("order_type"))),
                        c.getString(c.getColumnIndexOrThrow("partner_name")),
                        getNullableString(c, "supplier_id"),
                        getNullableString(c, "warehouse_id"),
                        OrderStatus.fromString(c.getString(c.getColumnIndexOrThrow("status"))),
                        LocalDate.parse(c.getString(c.getColumnIndexOrThrow("order_date"))),
                        LocalDate.parse(c.getString(c.getColumnIndexOrThrow("expected_date"))),
                        c.getString(c.getColumnIndexOrThrow("notes")),
                        rowItems == null ? java.util.Collections.emptyList() : rowItems
                ));
            }
        }
        return orders;
    }

    @Override
    public boolean orderExists(String orderId) {
        if (orderId == null) return false;
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT 1 FROM warehouse_orders WHERE id = ? LIMIT 1", new String[]{orderId.trim()})) {
            return c.moveToFirst();
        }
    }

    @Override
    public void saveOrder(Order order) {
        if (order.items().isEmpty()) {
            throw new IllegalArgumentException("Order must contain at least one product line item");
        }
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor chk = db.rawQuery("SELECT status FROM warehouse_orders WHERE id = ?", new String[]{order.id()})) {
                if (chk.moveToFirst() && OrderStatus.fromString(chk.getString(0)) == OrderStatus.COMPLETED) {
                    throw new IllegalArgumentException("Completed orders cannot be modified");
                }
            }
            ContentValues cv = new ContentValues();
            cv.put("order_type", order.type().name());
            cv.put("partner_name", order.partnerName());
            if (order.supplierId() == null) cv.putNull("supplier_id"); else cv.put("supplier_id", order.supplierId());
            if (order.warehouseId() == null) cv.putNull("warehouse_id"); else cv.put("warehouse_id", order.warehouseId());
            cv.put("status", order.status().name());
            cv.put("order_date", order.orderDate().toString());
            cv.put("expected_date", order.expectedDate().toString());
            cv.put("notes", order.notes());

            int updated = db.update("warehouse_orders", cv, "id = ?", new String[]{order.id()});
            if (updated == 0) {
                cv.put("id", order.id());
                db.insertOrThrow("warehouse_orders", null, cv);
            }

            db.delete("warehouse_order_items", "order_id = ?", new String[]{order.id()});
            for (var item : order.items()) {
                ContentValues iv = new ContentValues();
                iv.put("order_id", order.id());
                iv.put("product_id", item.productId());
                iv.put("quantity", item.quantity());
                iv.put("unit_price", item.unitPrice().toPlainString());
                db.insertOrThrow("warehouse_order_items", null, iv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<String> expiredSkusInOrder(Order order) {
        var expired = new ArrayList<String>();
        if (order == null || order.type() != OrderType.DISPATCH) {
            return expired;
        }
        for (var item : order.items()) {
            findProduct(item.productId()).ifPresent(p -> {
                if (p.isExpired()) {
                    expired.add(p.id() + " (" + p.name() + ")");
                }
            });
        }
        return expired;
    }

    public void fulfillOrder(String orderId, String operator) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            OrderType type;
            OrderStatus status;
            String partner;
            try (Cursor c = db.rawQuery(
                    "SELECT order_type, status, partner_name FROM warehouse_orders WHERE id = ?",
                    new String[]{orderId})) {
                if (!c.moveToFirst()) {
                    throw new IllegalArgumentException("Order not found: " + orderId);
                }
                type = OrderType.fromString(c.getString(0));
                status = OrderStatus.fromString(c.getString(1));
                partner = c.getString(2);
            }
            if (status != OrderStatus.PENDING) {
                throw new IllegalArgumentException("Only pending orders can be fulfilled");
            }
            var items = loadOrderItemsFor(db, orderId);
            if (items.isEmpty()) {
                throw new IllegalArgumentException("Order has no line items to fulfill");
            }
            var movementType = (type == OrderType.PURCHASE) ? MovementType.RECEIPT : MovementType.DISPATCH;
            var reason = (type == OrderType.PURCHASE ? "Received from " : "Dispatched to ") + partner;
            for (var item : items) {
                int delta = (type == OrderType.PURCHASE) ? item.quantity() : -item.quantity();
                applyStockChangeTx(db, item.productId(), movementType, delta, orderId, reason, operator);
            }
            ContentValues upd = new ContentValues();
            upd.put("status", OrderStatus.COMPLETED.name());
            db.update("warehouse_orders", upd, "id = ?", new String[]{orderId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void cancelOrder(String orderId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        db.beginTransaction();
        try {
            try (Cursor c = db.rawQuery("SELECT status FROM warehouse_orders WHERE id = ?", new String[]{orderId})) {
                if (!c.moveToFirst()) {
                    throw new IllegalArgumentException("Order not found: " + orderId);
                }
                if (OrderStatus.fromString(c.getString(0)) == OrderStatus.COMPLETED) {
                    throw new IllegalArgumentException("Completed orders cannot be cancelled");
                }
            }
            ContentValues upd = new ContentValues();
            upd.put("status", OrderStatus.CANCELLED.name());
            db.update("warehouse_orders", upd, "id = ?", new String[]{orderId});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // ---------- Suppliers & Warehouses ----------

    @Override
    public List<Supplier> getAllSuppliers() {
        var list = new ArrayList<Supplier>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT * FROM suppliers ORDER BY id ASC", null)) {
            while (c.moveToNext()) {
                list.add(new Supplier(
                        c.getString(c.getColumnIndexOrThrow("id")),
                        c.getString(c.getColumnIndexOrThrow("name")),
                        c.getString(c.getColumnIndexOrThrow("contact_name")),
                        c.getString(c.getColumnIndexOrThrow("email")),
                        c.getString(c.getColumnIndexOrThrow("phone")),
                        c.getString(c.getColumnIndexOrThrow("address")),
                        c.getInt(c.getColumnIndexOrThrow("lead_time_days")),
                        c.getString(c.getColumnIndexOrThrow("notes"))
                ));
            }
        }
        return list;
    }

    public boolean supplierExists(String id) {
        if (id == null) return false;
        try (Cursor c = helper.getReadableDatabase().rawQuery("SELECT 1 FROM suppliers WHERE id = ? LIMIT 1", new String[]{id.trim()})) {
            return c.moveToFirst();
        }
    }

    public void saveSupplier(Supplier s) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", s.name());
        cv.put("contact_name", s.contactName());
        cv.put("email", s.email());
        cv.put("phone", s.phone());
        cv.put("address", s.address());
        cv.put("lead_time_days", s.leadTimeDays());
        cv.put("notes", s.notes());
        db.beginTransaction();
        try {
            int updated = db.update("suppliers", cv, "id = ?", new String[]{s.id()});
            if (updated == 0) {
                cv.put("id", s.id());
                db.insertOrThrow("suppliers", null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteSupplier(String id) {
        return helper.getWritableDatabase().delete("suppliers", "id = ?", new String[]{id}) > 0;
    }

    public List<WarehouseLocation> getAllWarehouses() {
        var list = new ArrayList<WarehouseLocation>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery("SELECT * FROM warehouses ORDER BY id ASC", null)) {
            while (c.moveToNext()) {
                list.add(new WarehouseLocation(
                        c.getString(c.getColumnIndexOrThrow("id")),
                        c.getString(c.getColumnIndexOrThrow("name")),
                        c.getString(c.getColumnIndexOrThrow("address")),
                        c.getString(c.getColumnIndexOrThrow("manager_name")),
                        c.getInt(c.getColumnIndexOrThrow("capacity")),
                        c.getInt(c.getColumnIndexOrThrow("active")) != 0
                ));
            }
        }
        return list;
    }

    public boolean warehouseExists(String id) {
        if (id == null) return false;
        try (Cursor c = helper.getReadableDatabase().rawQuery("SELECT 1 FROM warehouses WHERE id = ? LIMIT 1", new String[]{id.trim()})) {
            return c.moveToFirst();
        }
    }

    public void saveWarehouse(WarehouseLocation w) {
        SQLiteDatabase db = helper.getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("name", w.name());
        cv.put("address", w.address());
        cv.put("manager_name", w.managerName());
        cv.put("capacity", w.capacity());
        cv.put("active", w.active() ? 1 : 0);
        db.beginTransaction();
        try {
            int updated = db.update("warehouses", cv, "id = ?", new String[]{w.id()});
            if (updated == 0) {
                cv.put("id", w.id());
                db.insertOrThrow("warehouses", null, cv);
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteWarehouse(String id) {
        return helper.getWritableDatabase().delete("warehouses", "id = ?", new String[]{id}) > 0;
    }

    public Map<String, Integer> getUnitsByWarehouse() {
        var map = new LinkedHashMap<String, Integer>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(
                "SELECT warehouse_id, COALESCE(SUM(quantity), 0) FROM products WHERE warehouse_id IS NOT NULL GROUP BY warehouse_id",
                null)) {
            while (c.moveToNext()) {
                map.put(c.getString(0), c.getInt(1));
            }
        }
        return map;
    }

    public AutoPilotReport runAutoPilot(boolean executeAutoPo, boolean quarantineExpired) {
        return AutoPilotEngine.run(executeAutoPo, quarantineExpired, this);
    }

    // ---------- Mappers ----------

    private Product mapProduct(Cursor c) {
        return new Product(
                c.getString(c.getColumnIndexOrThrow("id")),
                c.getString(c.getColumnIndexOrThrow("name")),
                c.getString(c.getColumnIndexOrThrow("category")),
                getNullableString(c, "supplier_id"),
                getNullableString(c, "warehouse_id"),
                c.getString(c.getColumnIndexOrThrow("bin_location")),
                LocalDate.parse(c.getString(c.getColumnIndexOrThrow("making_date"))),
                LocalDate.parse(c.getString(c.getColumnIndexOrThrow("expiry_date"))),
                new BigDecimal(c.getString(c.getColumnIndexOrThrow("cost_price"))),
                new BigDecimal(c.getString(c.getColumnIndexOrThrow("price"))),
                c.getInt(c.getColumnIndexOrThrow("quantity")),
                c.getInt(c.getColumnIndexOrThrow("reorder_level")),
                c.getString(c.getColumnIndexOrThrow("unit"))
        );
    }

    private List<StockMovement> queryMovements(String sql, String[] args) {
        var list = new ArrayList<StockMovement>();
        SQLiteDatabase db = helper.getReadableDatabase();
        try (Cursor c = db.rawQuery(sql, args)) {
            while (c.moveToNext()) {
                String ts = getNullableString(c, "created_at");
                list.add(new StockMovement(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        c.getString(c.getColumnIndexOrThrow("product_id")),
                        c.getString(c.getColumnIndexOrThrow("product_name")),
                        getNullableString(c, "warehouse_id"),
                        MovementType.fromString(c.getString(c.getColumnIndexOrThrow("movement_type"))),
                        c.getInt(c.getColumnIndexOrThrow("quantity_delta")),
                        c.getInt(c.getColumnIndexOrThrow("quantity_before")),
                        c.getInt(c.getColumnIndexOrThrow("quantity_after")),
                        c.getString(c.getColumnIndexOrThrow("reference_no")),
                        c.getString(c.getColumnIndexOrThrow("reason")),
                        c.getString(c.getColumnIndexOrThrow("created_by")),
                        ts == null ? null : LocalDateTime.parse(ts, TS_FMT),
                        c.getString(c.getColumnIndexOrThrow("prev_hash")),
                        c.getString(c.getColumnIndexOrThrow("entry_hash"))
                ));
            }
        }
        return list;
    }

    private Map<String, List<OrderItem>> loadAllOrderItems(SQLiteDatabase db) {
        var map = new LinkedHashMap<String, List<OrderItem>>();
        String sql = "SELECT i.*, COALESCE(p.name, '') AS product_name FROM warehouse_order_items i "
                + "LEFT JOIN products p ON p.id = i.product_id ORDER BY i.id ASC";
        try (Cursor c = db.rawQuery(sql, null)) {
            while (c.moveToNext()) {
                String orderId = c.getString(c.getColumnIndexOrThrow("order_id"));
                map.computeIfAbsent(orderId, k -> new ArrayList<>()).add(new OrderItem(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        orderId,
                        c.getString(c.getColumnIndexOrThrow("product_id")),
                        c.getString(c.getColumnIndexOrThrow("product_name")),
                        c.getInt(c.getColumnIndexOrThrow("quantity")),
                        new BigDecimal(c.getString(c.getColumnIndexOrThrow("unit_price")))
                ));
            }
        }
        return map;
    }

    private List<OrderItem> loadOrderItemsFor(SQLiteDatabase db, String orderId) {
        var list = new ArrayList<OrderItem>();
        String sql = "SELECT i.*, COALESCE(p.name, '') AS product_name FROM warehouse_order_items i "
                + "LEFT JOIN products p ON p.id = i.product_id WHERE i.order_id = ? ORDER BY i.id ASC";
        try (Cursor c = db.rawQuery(sql, new String[]{orderId})) {
            while (c.moveToNext()) {
                list.add(new OrderItem(
                        c.getLong(c.getColumnIndexOrThrow("id")),
                        orderId,
                        c.getString(c.getColumnIndexOrThrow("product_id")),
                        c.getString(c.getColumnIndexOrThrow("product_name")),
                        c.getInt(c.getColumnIndexOrThrow("quantity")),
                        new BigDecimal(c.getString(c.getColumnIndexOrThrow("unit_price")))
                ));
            }
        }
        return list;
    }

    private static String getNullableString(Cursor c, String column) {
        int idx = c.getColumnIndexOrThrow(column);
        return c.isNull(idx) ? null : c.getString(idx);
    }
}
