package web;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import model.AuthService;
import model.Database;
import model.LoginThrottle;
import model.Order;
import model.Order.OrderStatus;
import model.Order.OrderType;
import model.OrderItem;
import model.OrderModel;
import model.Product;
import model.ProductModel;
import model.StockMovement.MovementType;
import model.StockMovementModel;
import model.Supplier;
import model.SupplierModel;
import model.UserAccount;
import model.UserAccount.Role;
import model.WarehouseHttpServer;
import model.WarehouseLocation;
import model.WarehouseModel;

/**
 * The website version of the warehouse software. Pages are rendered on the
 * server as HTML and every action is a normal form POST followed by a redirect,
 * so nothing has to run in the browser.
 *
 * It shares the models, database and business rules with the desktop app and
 * the phone's REST API, which is what keeps all three versions in agreement.
 *
 * Sign-ins go through the same AuthService the REST API uses, so the accounts
 * created here are the accounts the desktop app and the phone sign in with.
 */
public final class WebUi {
    private final AuthService auth;
    private final ProductModel products;
    private final OrderModel orders;
    private final StockMovementModel movements;
    private final SupplierModel suppliers;
    private final WarehouseModel warehouses;
    private final Runnable onDataMutated;
    private LoginThrottle loginThrottle = new LoginThrottle();

    public WebUi(AuthService auth, ProductModel products, OrderModel orders,
                 StockMovementModel movements, SupplierModel suppliers,
                 WarehouseModel warehouses, Runnable onDataMutated) {
        this.auth = auth;
        this.products = products;
        this.orders = orders;
        this.movements = movements;
        this.suppliers = suppliers;
        this.warehouses = warehouses;
        this.onDataMutated = onDataMutated;
    }

    public void register(WarehouseHttpServer server) {
        // Share the server's limiter so guesses at the API and the login page add up.
        this.loginThrottle = server.getLoginThrottle();
        server.addHandler("/app.css", this::serveCss);
        server.addHandler("/theme", this::handleTheme);
        server.addHandler("/login", this::handleLogin);
        server.addHandler("/logout", this::handleLogout);
        server.addHandler("/inventory/save", guarded(this::saveProduct));
        server.addHandler("/inventory/delete", guarded(this::deleteProduct));
        server.addHandler("/inventory", guarded(this::showInventory));
        server.addHandler("/orders/create", guarded(this::createOrder));
        server.addHandler("/orders/fulfill", guarded(this::fulfillOrder));
        server.addHandler("/orders/cancel", guarded(this::cancelOrder));
        server.addHandler("/orders", guarded(this::showOrders));
        server.addHandler("/movements/record", guarded(this::recordMovement));
        server.addHandler("/movements", guarded(this::showMovements));
        server.addHandler("/suppliers/save", guarded(this::saveSupplier));
        server.addHandler("/suppliers/delete", guarded(this::deleteSupplier));
        server.addHandler("/suppliers", guarded(this::showSuppliers));
        server.addHandler("/warehouses/save", guarded(this::saveWarehouse));
        server.addHandler("/warehouses/delete", guarded(this::deleteWarehouse));
        server.addHandler("/warehouses", guarded(this::showWarehouses));
        server.addHandler("/users/create", adminOnly(this::createUser));
        server.addHandler("/users/password", adminOnly(this::resetPassword));
        server.addHandler("/users/role", adminOnly(this::changeRole));
        server.addHandler("/users/active", adminOnly(this::changeActive));
        server.addHandler("/users", adminOnly(this::showUsers));
        server.addHandler("/", guarded(this::showDashboard));
    }

    // ---------- Routing plumbing ----------

    /** A page that already knows who is looking at it. */
    @FunctionalInterface
    private interface PageHandler {
        void handle(HttpExchange ex, UserAccount user) throws IOException;
    }

    /** Wraps a page so an unauthenticated visitor is sent to the sign-in form. */
    private com.sun.net.httpserver.HttpHandler guarded(PageHandler handler) {
        return guarded(null, handler);
    }

    /** Same, but the page also needs the administrator role. */
    private com.sun.net.httpserver.HttpHandler adminOnly(PageHandler handler) {
        return guarded(Role.ADMIN, handler);
    }

    private com.sun.net.httpserver.HttpHandler guarded(Role required, PageHandler handler) {
        return ex -> {
            try {
                Optional<UserAccount> user = signedInUser(ex);
                if (user.isEmpty()) {
                    redirect(ex, "/login");
                    return;
                }
                if (required == Role.ADMIN && !user.get().isAdmin()) {
                    redirect(ex, "/?err=" + enc("That section is for administrators only"));
                    return;
                }
                handler.handle(ex, user.get());
            } catch (IllegalArgumentException e) {
                // These messages are written for the person using the page.
                redirect(ex, backTo(ex) + "?err=" + enc(message(e)));
            } catch (RuntimeException e) {
                // Anything else is ours to fix, not theirs to read: the detail
                // goes to the server log and the page says something plain.
                System.err.println("Web request failed: " + ex.getRequestURI().getPath());
                e.printStackTrace();
                redirect(ex, backTo(ex) + "?err="
                        + enc("Something went wrong handling that. Please try again."));
            }
        };
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.toString() : e.getMessage();
    }

    /** Where to bounce back to when an action fails: the section the form lives in. */
    private static String backTo(HttpExchange ex) {
        String path = ex.getRequestURI().getPath();
        for (String section : List.of("/inventory", "/orders", "/movements",
                "/suppliers", "/warehouses", "/users")) {
            if (path.startsWith(section)) {
                return section;
            }
        }
        return "/";
    }

    private void serveCss(HttpExchange ex) throws IOException {
        byte[] bytes = Html.CSS.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/css; charset=utf-8");
        ex.getResponseHeaders().set("Cache-Control", "max-age=3600");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    // ---------- Appearance ----------

    /**
     * Remembers the dark or light choice in its own cookie, then returns to the
     * page the button was pressed on. No sign-in needed: it is only a look, and
     * it is deliberately a POST so that opening a link cannot change it.
     */
    private void handleTheme(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            redirect(ex, "/");
            return;
        }
        FormData form = FormData.parse(readBody(ex));
        String theme = Html.theme(form.get("to"));
        ex.getResponseHeaders().add("Set-Cookie",
                "wmtheme=" + theme + "; Path=/; HttpOnly; SameSite=Lax; Max-Age="
                        + (365 * 24 * 60 * 60));
        redirect(ex, safeReturnPath(form.get("next")));
    }

    /** Only this site's own paths are accepted, so the button cannot be aimed elsewhere. */
    private static String safeReturnPath(String next) {
        if (next == null || !next.startsWith("/") || next.startsWith("//") || next.contains("\\")) {
            return "/";
        }
        return next;
    }

    // ---------- Sign in ----------

    private void handleLogin(HttpExchange ex) throws IOException {
        if ("POST".equalsIgnoreCase(ex.getRequestMethod())) {
            FormData form = FormData.parse(readBody(ex));
            String key = LoginThrottle.key(
                    WarehouseHttpServer.callerAddress(ex), form.get("username"));

            var wait = loginThrottle.retryAfter(key);
            if (!wait.isZero()) {
                sendHtml(ex, 429, Html.loginPage(themeCookie(ex),
                        "Too many failed sign-ins. Try again in " + wait.toMinutes() + " min.",
                        null));
                return;
            }
            try {
                var session = auth.login(form.get("username"), form.get("password"), "web-browser");
                loginThrottle.recordSuccess(key);
                ex.getResponseHeaders().add("Set-Cookie",
                        "wmsession=" + session.token() + "; Path=/; HttpOnly; SameSite=Lax"
                                + secureFlag(ex) + "; Max-Age="
                                + (AuthService.SESSION_DAYS * 24 * 60 * 60));
                redirect(ex, "/");
            } catch (IllegalArgumentException e) {
                loginThrottle.recordFailure(key);
                sendHtml(ex, 401, Html.loginPage(themeCookie(ex), message(e), null));
            }
            return;
        }
        // Reaching /login while already signed in is harmless; show the form anyway.
        sendHtml(ex, 200, Html.loginPage(themeCookie(ex), null,
                FormData.parse(ex.getRequestURI().getRawQuery()).get("msg")));
    }

    private void handleLogout(HttpExchange ex) throws IOException {
        auth.logout(sessionCookie(ex));
        ex.getResponseHeaders().add("Set-Cookie", "wmsession=; Path=/; Max-Age=0");
        redirect(ex, "/login?msg=" + enc("Signed out"));
    }

    /**
     * Marks the session cookie HTTPS-only when the request arrived over HTTPS.
     * The hosted server sits behind a proxy that ends TLS and says so in
     * X-Forwarded-Proto. On a plain LAN workstation there is no HTTPS, and
     * setting the flag there would make the browser drop the cookie and no
     * sign-in would ever stick.
     */
    private static String secureFlag(HttpExchange ex) {
        String proto = ex.getRequestHeaders().getFirst("X-Forwarded-Proto");
        return proto != null && proto.toLowerCase().contains("https") ? "; Secure" : "";
    }

    /** Who the browser's cookie belongs to, if the session is still valid. */
    private Optional<UserAccount> signedInUser(HttpExchange ex) {
        return auth.userForToken(sessionCookie(ex));
    }

    private static String sessionCookie(HttpExchange ex) {
        return cookie(ex, "wmsession");
    }

    /** The look this browser last chose, defaulting to dark. */
    private static String themeCookie(HttpExchange ex) {
        return Html.theme(cookie(ex, "wmtheme"));
    }

    private static String cookie(HttpExchange ex, String name) {
        String header = ex.getRequestHeaders().getFirst("Cookie");
        if (header == null) {
            return null;
        }
        String prefix = name + "=";
        for (String part : header.split(";")) {
            String piece = part.trim();
            if (piece.startsWith(prefix)) {
                String value = piece.substring(prefix.length()).trim();
                return value.isEmpty() ? null : value;
            }
        }
        return null;
    }

    // ---------- Pages ----------

    private void showDashboard(HttpExchange ex, UserAccount user) throws IOException {
        // "/" is the catch-all context, so anything unrecognised lands here.
        if (!"/".equals(ex.getRequestURI().getPath())) {
            sendHtml(ex, 404, Html.page(themeCookie(ex), "Not found", "/", user, null,
                    "No such page.", "<p class=\"muted\">Check the address, or pick a section from the menu.</p>"));
            return;
        }
        var query = query(ex);
        String body = WebPages.dashboard(products.getAll(), movements.getRecent(10),
                movements.verifyLedgerIntegrity(), orders.getAll());
        render(ex, "Dashboard", "/", user, query, body);
    }

    private void showInventory(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        String search = query.get("q");
        String filter = query.get("filter", "ALL");
        String editId = query.get("edit");

        var list = search.isEmpty() ? products.getAll() : products.search(search);
        list = WebPages.applyFilter(list, filter);
        Product editing = editId.isEmpty() ? null : products.find(editId).orElse(null);

        String body = WebPages.inventory(list, editing, search, filter,
                supplierOptions(), warehouseOptions());
        render(ex, "Inventory", "/inventory", user, query, body);
    }

    private void saveProduct(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        boolean creating = "true".equals(form.get("creating"));
        var product = new Product(
                form.get("id"),
                form.get("name"),
                form.get("category", "General"),
                form.getNullable("supplierId"),
                form.getNullable("warehouseId"),
                form.get("binLocation", "A-01-01"),
                LocalDate.parse(form.get("makingDate")),
                LocalDate.parse(form.get("expiryDate")),
                new BigDecimal(form.get("costPrice", "0.00")),
                new BigDecimal(form.get("price", "0.00")),
                form.getInt("quantity", 0),
                form.getInt("reorderLevel", 10),
                form.get("unit", "pcs")
        );
        if (creating && products.exists(product.id())) {
            throw new IllegalArgumentException("SKU '" + product.id() + "' already exists");
        }
        products.save(product);
        mutated();
        redirect(ex, "/inventory?msg=" + enc("Saved " + product.id()));
    }

    private void deleteProduct(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        boolean removed = products.remove(id);
        mutated();
        redirect(ex, "/inventory?msg=" + enc(removed ? "Deleted " + id : "Nothing to delete"));
    }

    private void showOrders(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        String body = WebPages.orders(orders.getAll(), products.getAll(),
                supplierOptions(), warehouseOptions());
        render(ex, "Orders", "/orders", user, query, body);
    }

    private void createOrder(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        if (orders.exists(id)) {
            throw new IllegalArgumentException("Order '" + id + "' already exists");
        }
        var items = new ArrayList<OrderItem>();
        for (int slot = 1; slot <= 3; slot++) {
            String productId = form.get("item" + slot + "_product");
            int qty = form.getInt("item" + slot + "_qty", 0);
            if (productId.isEmpty() || qty <= 0) {
                continue;
            }
            Product p = products.find(productId)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown product on order line"));
            items.add(new OrderItem(0L, id, p.id(), p.name(), qty, p.price()));
        }
        if (items.isEmpty()) {
            throw new IllegalArgumentException("Add at least one order line with a quantity");
        }
        var order = new Order(
                id,
                OrderType.fromString(form.get("type", OrderType.DISPATCH.name())),
                form.get("partnerName"),
                form.getNullable("supplierId"),
                form.getNullable("warehouseId"),
                OrderStatus.PENDING,
                LocalDate.parse(form.get("orderDate", LocalDate.now().toString())),
                LocalDate.parse(form.get("expectedDate", LocalDate.now().plusDays(3).toString())),
                form.get("notes"),
                items
        );
        orders.save(order);
        mutated();
        redirect(ex, "/orders?msg=" + enc("Created order " + id));
    }

    private void fulfillOrder(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        orders.fulfillOrder(id, user.displayName());
        mutated();
        redirect(ex, "/orders?msg=" + enc("Fulfilled " + id));
    }

    private void cancelOrder(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        orders.cancelOrder(id);
        mutated();
        redirect(ex, "/orders?msg=" + enc("Cancelled " + id));
    }

    private void showMovements(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        String search = query.get("q");
        var list = search.isEmpty() ? movements.getRecent(80) : movements.search(search, null);
        String body = WebPages.movements(list, movements.verifyLedgerIntegrity(),
                productOptions(), search);
        render(ex, "Stock Ledger", "/movements", user, query, body);
    }

    private void recordMovement(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        var saved = movements.recordMovement(
                form.get("productId"),
                MovementType.fromString(form.get("type", "RECEIPT")),
                form.getInt("amount", 0),
                form.get("referenceNo", "WEB"),
                form.get("reason", "Recorded from web terminal"),
                user.displayName()
        );
        mutated();
        redirect(ex, "/movements?msg=" + enc(
                saved.productId() + " " + saved.formattedDelta() + " → " + saved.quantityAfter()));
    }

    private void showSuppliers(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        String editId = query.get("edit");
        Supplier editing = editId.isEmpty() ? null : suppliers.find(editId).orElse(null);
        String body = WebPages.suppliers(suppliers.getAll(),
                suppliers.getProductCountsBySupplier(), editing);
        render(ex, "Suppliers", "/suppliers", user, query, body);
    }

    private void saveSupplier(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        boolean creating = "true".equals(form.get("creating"));
        var supplier = new Supplier(
                form.get("id"),
                form.get("name"),
                form.get("contactName"),
                form.get("email"),
                form.get("phone"),
                form.get("address"),
                form.getInt("leadTimeDays", 7),
                form.get("notes")
        );
        if (creating && suppliers.exists(supplier.id())) {
            throw new IllegalArgumentException("Supplier '" + supplier.id() + "' already exists");
        }
        suppliers.save(supplier);
        mutated();
        redirect(ex, "/suppliers?msg=" + enc("Saved " + supplier.id()));
    }

    private void deleteSupplier(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        boolean removed = suppliers.remove(id);
        mutated();
        redirect(ex, "/suppliers?msg=" + enc(removed ? "Deleted " + id : "Nothing to delete"));
    }

    private void showWarehouses(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        String editId = query.get("edit");
        WarehouseLocation editing = editId.isEmpty() ? null : warehouses.find(editId).orElse(null);
        String body = WebPages.warehouses(warehouses.getAll(), warehouses.getUnitsByWarehouse(),
                warehouses.getSkuCountsByWarehouse(), editing);
        render(ex, "Warehouses", "/warehouses", user, query, body);
    }

    private void saveWarehouse(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        boolean creating = "true".equals(form.get("creating"));
        var warehouse = new WarehouseLocation(
                form.get("id"),
                form.get("name"),
                form.get("address"),
                form.get("managerName"),
                form.getInt("capacity", 1000),
                form.has("active")
        );
        if (creating && warehouses.exists(warehouse.id())) {
            throw new IllegalArgumentException("Warehouse '" + warehouse.id() + "' already exists");
        }
        warehouses.save(warehouse);
        mutated();
        redirect(ex, "/warehouses?msg=" + enc("Saved " + warehouse.id()));
    }

    private void deleteWarehouse(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String id = form.get("id");
        boolean removed = warehouses.remove(id);
        mutated();
        redirect(ex, "/warehouses?msg=" + enc(removed ? "Deleted " + id : "Nothing to delete"));
    }

    // ---------- Users (administrators only) ----------

    private void showUsers(HttpExchange ex, UserAccount user) throws IOException {
        var query = query(ex);
        render(ex, "Users", "/users", user, query, WebPages.users(auth.getAll(), user));
    }

    private void createUser(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        var created = auth.createUser(
                form.get("username"),
                form.get("password"),
                form.get("fullName"),
                Role.fromString(form.get("role", "STAFF"))
        );
        redirect(ex, "/users?msg=" + enc(
                "Created " + created.username() + " as " + created.role()));
    }

    private void resetPassword(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String target = form.get("username");
        auth.setPassword(target, form.get("password"));
        redirect(ex, "/users?msg=" + enc(
                "New password set for " + target + " - their devices must sign in again"));
    }

    private void changeRole(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String target = form.get("username");
        Role role = Role.fromString(form.get("role"));
        auth.setRole(target, role);
        redirect(ex, "/users?msg=" + enc(target + " is now " + role));
    }

    private void changeActive(HttpExchange ex, UserAccount user) throws IOException {
        FormData form = postForm(ex);
        String target = form.get("username");
        boolean active = "true".equals(form.get("active"));
        auth.setActive(target, active);
        redirect(ex, "/users?msg=" + enc(
                target + (active ? " can sign in again" : " is disabled and signed out everywhere")));
    }

    // ---------- Shared helpers ----------

    private List<String[]> supplierOptions() {
        var out = new ArrayList<String[]>();
        for (Supplier s : suppliers.getAll()) {
            out.add(new String[]{s.id(), s.id() + " · " + s.name()});
        }
        return out;
    }

    private List<String[]> warehouseOptions() {
        var out = new ArrayList<String[]>();
        for (WarehouseLocation w : warehouses.getAll()) {
            out.add(new String[]{w.id(), w.id() + " · " + w.name()});
        }
        return out;
    }

    private List<String[]> productOptions() {
        var out = new ArrayList<String[]>();
        for (Product p : products.getAll()) {
            out.add(new String[]{p.id(), p.id() + " · " + p.name()});
        }
        return out;
    }

    private void mutated() {
        if (onDataMutated != null) {
            onDataMutated.run();
        }
    }

    private void render(HttpExchange ex, String title, String activePath, UserAccount user,
                        FormData query, String body) throws IOException {
        sendHtml(ex, 200, Html.page(themeCookie(ex), title, activePath, user,
                query.get("msg"), query.get("err"), body));
    }

    private static FormData query(HttpExchange ex) {
        return FormData.parse(ex.getRequestURI().getRawQuery());
    }

    /** Reads a posted form, rejecting GET so a link cannot trigger a change. */
    private static FormData postForm(HttpExchange ex) throws IOException {
        if (!"POST".equalsIgnoreCase(ex.getRequestMethod())) {
            throw new IllegalArgumentException("This action needs to be submitted as a form");
        }
        return FormData.parse(readBody(ex));
    }

    private static String readBody(HttpExchange ex) throws IOException {
        return new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    }

    private static void redirect(HttpExchange ex, String location) throws IOException {
        ex.getResponseHeaders().set("Location", location);
        ex.sendResponseHeaders(303, -1);
        ex.close();
    }

    private static void sendHtml(HttpExchange ex, int status, String html) throws IOException {
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String enc(String text) {
        return URLEncoder.encode(text == null ? "" : text, StandardCharsets.UTF_8);
    }
}
