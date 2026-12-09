package web;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import model.Order;
import model.Order.OrderStatus;
import model.Order.OrderType;
import model.OrderItem;
import model.Product;
import model.StockMovement;
import model.StockMovement.MovementType;
import model.StockMovementModel.IntegrityReport;
import model.Supplier;
import model.UserAccount;
import model.WarehouseLocation;

/**
 * Renders each page body. Kept apart from WebUi so routing and HTML stay
 * readable on their own.
 */
public final class WebPages {
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd MMM HH:mm");

    private WebPages() {
    }

    // ---------- Dashboard ----------

    public static String dashboard(List<Product> products, List<StockMovement> recent,
                                   IntegrityReport integrity, List<Order> orders) {
        long units = products.stream().mapToLong(Product::quantity).sum();
        BigDecimal value = products.stream().map(Product::stockValue)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long low = products.stream().filter(Product::isLowStock).count();
        long expiring = products.stream().filter(Product::isExpiringSoon).count();
        long expired = products.stream().filter(Product::isExpired).count();
        long pending = orders.stream().filter(o -> o.status() == OrderStatus.PENDING).count();

        var sb = new StringBuilder("<section class=\"statgrid\">");
        sb.append(Html.stat("Stock on hand", count(units) + " units",
                        count(products.size()) + " SKUs across all sites"))
                .append(Html.stat("Retail value", money(value), "at selling price"))
                .append(Html.stat("Pending orders", count(pending), "awaiting fulfilment"))
                .append("</section>");

        sb.append("<h2>Ledger integrity</h2>")
                .append(Html.statusLine(integrity.valid(), integrity.detail()));

        // The three counts sit directly above the rows they are counting.
        sb.append("<h2>Needs attention</h2>")
                .append("<section class=\"statgrid\">")
                .append(Html.statAlert("Low stock", count(low), "at or below reorder level", "warn"))
                .append(Html.statAlert("Expiring soon", count(expiring), "within 30 days", "warn"))
                .append(Html.statAlert("Expired", count(expired), "needs quarantine", "bad"))
                .append("</section>");

        var watch = new ArrayList<Product>();
        for (Product p : products) {
            if (p.isLowStock() || p.isExpired() || p.isExpiringSoon()) {
                watch.add(p);
            }
        }
        if (watch.isEmpty()) {
            sb.append("<p class=\"muted\">Nothing low, expiring or expired. Stock is healthy.</p>");
        } else {
            sb.append("<div class=\"tablewrap\"><table><thead><tr><th>SKU</th><th>Name</th>")
                    .append("<th class=\"num\">Qty</th><th class=\"num\">Reorder at</th>")
                    .append("<th class=\"date\">Expires</th><th>Status</th></tr></thead><tbody>");
            for (Product p : watch) {
                sb.append("<tr><td>").append(Html.sku(p.id()))
                        .append("</td><td>").append(Html.esc(p.name()))
                        .append("</td><td class=\"num\">").append(count(p.quantity()))
                        .append("</td><td class=\"num\">").append(count(p.reorderLevel()))
                        .append("</td><td class=\"date\">").append(Html.esc(p.expiryDate().toString()))
                        .append("</td><td>").append(Html.badge(p.status()))
                        .append("</td></tr>");
            }
            sb.append("</tbody></table></div>");
        }

        sb.append("<h2>Latest stock movements</h2>");
        sb.append(movementTable(recent, false));
        return sb.toString();
    }

    // ---------- Inventory ----------

    public static List<Product> applyFilter(List<Product> list, String filter) {
        if (filter == null || filter.isBlank() || "ALL".equals(filter)) {
            return list;
        }
        var out = new ArrayList<Product>();
        for (Product p : list) {
            boolean keep = switch (filter) {
                case "LOW" -> p.isLowStock();
                case "EXPIRING" -> p.isExpiringSoon();
                case "EXPIRED" -> p.isExpired();
                default -> true;
            };
            if (keep) {
                out.add(p);
            }
        }
        return out;
    }

    public static String inventory(List<Product> list, Product editing, String search,
                                   String filter, List<String[]> supplierOpts,
                                   List<String[]> warehouseOpts) {
        var sb = new StringBuilder();

        sb.append("<div class=\"toolbar\"><form method=\"get\" action=\"/inventory\">")
                .append("<input name=\"q\" placeholder=\"Search SKU, name, category or bin\" value=\"")
                .append(Html.esc(search)).append("\">")
                .append("<input type=\"hidden\" name=\"filter\" value=\"").append(Html.esc(filter)).append("\">")
                .append("<button class=\"primary\" type=\"submit\">Search</button></form>");
        for (String[] f : new String[][]{{"ALL", "All"}, {"LOW", "Low stock"},
                {"EXPIRING", "Expiring"}, {"EXPIRED", "Expired"}}) {
            boolean active = f[0].equals(filter);
            sb.append("<a class=\"pill").append(active ? " active" : "")
                    .append("\" href=\"/inventory?filter=").append(f[0])
                    .append(search.isEmpty() ? "" : "&q=" + Html.esc(search))
                    .append("\">").append(f[1]).append("</a>");
        }
        sb.append("</div>");

        sb.append("<div class=\"tablewrap\"><table><thead><tr><th>SKU</th><th>Name</th><th>Category</th>")
                .append("<th>Bin</th><th class=\"num\">Qty</th><th class=\"num\">Price</th>")
                .append("<th class=\"num\">Value</th><th class=\"date\">Expires</th><th>Status</th><th></th></tr></thead><tbody>");
        if (list.isEmpty()) {
            sb.append("<tr><td colspan=\"10\" class=\"muted\">No products match.</td></tr>");
        }
        for (Product p : list) {
            sb.append("<tr><td>").append(Html.sku(p.id()))
                    .append("</td><td>").append(Html.esc(p.name()))
                    .append("</td><td>").append(Html.esc(p.category()))
                    .append("</td><td>").append(Html.sku(p.binLocation()))
                    .append("</td><td class=\"num\">").append(count(p.quantity()))
                    .append(' ').append(Html.esc(p.unit()))
                    .append("</td><td class=\"num\">").append(money(p.price()))
                    .append("</td><td class=\"num\">").append(money(p.stockValue()))
                    .append("</td><td class=\"date\">").append(Html.esc(p.expiryDate().toString()))
                    .append("</td><td>").append(Html.badge(p.status()))
                    .append("</td><td><div class=\"rowactions\">")
                    .append("<a class=\"linkbtn\" href=\"/inventory?edit=")
                    .append(Html.esc(p.id())).append("\">Edit</a>")
                    .append("<form class=\"inline\" method=\"post\" action=\"/inventory/delete\">")
                    .append("<input type=\"hidden\" name=\"id\" value=\"").append(Html.esc(p.id())).append("\">")
                    .append("<button class=\"danger small\" type=\"submit\">Delete</button></form>")
                    .append("</div></td></tr>");
        }
        sb.append("</tbody></table></div>");

        boolean creating = editing == null;
        sb.append("<h2>").append(creating ? "Add a product" : "Edit " + Html.esc(editing.id())).append("</h2>");
        sb.append("<form class=\"grid card\" method=\"post\" action=\"/inventory/save\">")
                .append("<input type=\"hidden\" name=\"creating\" value=\"").append(creating).append("\">");
        if (creating) {
            sb.append(Html.textField("SKU", "id", "", true));
        } else {
            sb.append("<label>SKU<input name=\"id\" value=\"").append(Html.esc(editing.id()))
                    .append("\" readonly></label>");
        }
        sb.append(Html.textField("Name", "name", creating ? "" : editing.name(), true))
                .append(Html.textField("Category", "category", creating ? "General" : editing.category(), false))
                .append(Html.select("Supplier", "supplierId", supplierOpts,
                        creating ? "" : nullSafe(editing.supplierId()), true))
                .append(Html.select("Warehouse", "warehouseId", warehouseOpts,
                        creating ? "" : nullSafe(editing.warehouseId()), true))
                .append(Html.textField("Bin location", "binLocation",
                        creating ? "A-01-01" : editing.binLocation(), false))
                .append(Html.dateField("Made on", "makingDate",
                        creating ? LocalDate.now().toString() : editing.makingDate().toString()))
                .append(Html.dateField("Expires on", "expiryDate",
                        creating ? LocalDate.now().plusDays(180).toString() : editing.expiryDate().toString()))
                .append(Html.numberField("Cost price", "costPrice",
                        creating ? "0.00" : editing.costPrice().toPlainString(), "0.01"))
                .append(Html.numberField("Selling price", "price",
                        creating ? "0.00" : editing.price().toPlainString(), "0.01"))
                .append(Html.numberField("Quantity", "quantity",
                        creating ? "0" : String.valueOf(editing.quantity()), "1"))
                .append(Html.numberField("Reorder level", "reorderLevel",
                        creating ? "10" : String.valueOf(editing.reorderLevel()), "1"))
                .append(Html.textField("Unit", "unit", creating ? "pcs" : editing.unit(), false))
                .append("<button class=\"primary\" type=\"submit\">")
                .append(creating ? "Add product" : "Save changes").append("</button>");
        if (!creating) {
            sb.append("<a class=\"linkbtn\" href=\"/inventory\">Cancel</a>");
        }
        sb.append("</form>");
        return sb.toString();
    }

    // ---------- Orders ----------

    public static String orders(List<Order> list, List<Product> products,
                                List<String[]> supplierOpts, List<String[]> warehouseOpts) {
        var sb = new StringBuilder();
        sb.append("<div class=\"tablewrap\"><table><thead><tr><th>Order</th><th>Type</th><th>Partner</th>")
                .append("<th>Status</th><th class=\"num\">Units</th><th class=\"num\">Total</th>")
                .append("<th class=\"date\">Expected</th><th>Lines</th><th></th></tr></thead><tbody>");
        if (list.isEmpty()) {
            sb.append("<tr><td colspan=\"9\" class=\"muted\">No orders yet.</td></tr>");
        }
        for (Order o : list) {
            var lines = new StringBuilder();
            for (OrderItem it : o.items()) {
                if (!lines.isEmpty()) {
                    lines.append("<br>");
                }
                lines.append(Html.sku(it.productId())).append(" × ").append(it.quantity());
            }
            sb.append("<tr><td>").append(Html.sku(o.id()))
                    .append("</td><td>").append(Html.esc(o.type().label()))
                    .append("</td><td>").append(Html.esc(o.partnerName()))
                    .append("</td><td>").append(Html.badge(o.status().name()))
                    .append("</td><td class=\"num\">").append(count(o.totalUnits()))
                    .append("</td><td class=\"num\">").append(money(o.totalAmount()))
                    .append("</td><td class=\"date\">").append(Html.esc(o.expectedDate().toString()))
                    .append("</td><td class=\"muted\">").append(lines)
                    .append("</td><td><div class=\"rowactions\">");
            if (o.status() == OrderStatus.PENDING) {
                sb.append("<form class=\"inline\" method=\"post\" action=\"/orders/fulfill\">")
                        .append("<input type=\"hidden\" name=\"id\" value=\"").append(Html.esc(o.id())).append("\">")
                        .append("<button class=\"primary small\" type=\"submit\">Fulfil</button></form>")
                        .append("<form class=\"inline\" method=\"post\" action=\"/orders/cancel\">")
                        .append("<input type=\"hidden\" name=\"id\" value=\"").append(Html.esc(o.id())).append("\">")
                        .append("<button class=\"danger small\" type=\"submit\">Cancel</button></form>");
            } else {
                sb.append("<span class=\"muted\">Closed</span>");
            }
            sb.append("</div></td></tr>");
        }
        sb.append("</tbody></table></div>");

        var productOpts = new ArrayList<String[]>();
        for (Product p : products) {
            productOpts.add(new String[]{p.id(), p.id() + " · " + p.name() + " (" + money(p.price()) + ")"});
        }

        // Built from the enum so the form can never offer a type the model rejects.
        var typeOpts = new ArrayList<String[]>();
        for (OrderType t : OrderType.values()) {
            typeOpts.add(new String[]{t.name(), t.label()});
        }

        sb.append("<h2>Create an order</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/orders/create\">")
                .append(Html.textField("Order ID", "id", suggestOrderId(list), true))
                .append(Html.select("Type", "type", typeOpts, OrderType.DISPATCH.name(), false))
                .append(Html.textField("Partner name", "partnerName", "", true))
                .append(Html.select("Supplier", "supplierId", supplierOpts, "", true))
                .append(Html.select("Warehouse", "warehouseId", warehouseOpts, "", true))
                .append(Html.dateField("Order date", "orderDate", LocalDate.now().toString()))
                .append(Html.dateField("Expected date", "expectedDate", LocalDate.now().plusDays(3).toString()))
                .append(Html.textField("Notes", "notes", "", false));
        // Three fixed lines keeps the form working without any JavaScript.
        for (int slot = 1; slot <= 3; slot++) {
            sb.append(Html.select("Line " + slot + " product", "item" + slot + "_product",
                            productOpts, "", true))
                    .append(Html.numberField("Line " + slot + " qty", "item" + slot + "_qty", "", "1"));
        }
        sb.append("<button class=\"primary\" type=\"submit\">Create order</button></form>");
        return sb.toString();
    }

    private static String suggestOrderId(List<Order> existing) {
        String stamp = LocalDate.now().toString().replace("-", "").substring(2);
        int n = existing.size() + 1;
        return "ORD-" + stamp + "-" + n;
    }

    // ---------- Stock ledger ----------

    public static String movements(List<StockMovement> list, IntegrityReport integrity,
                                   List<String[]> productOpts, String search) {
        var sb = new StringBuilder();
        sb.append(Html.statusLine(integrity.valid(), integrity.detail()));

        sb.append("<div class=\"toolbar\"><form method=\"get\" action=\"/movements\">")
                .append("<input name=\"q\" placeholder=\"Search SKU, reference or reason\" value=\"")
                .append(Html.esc(search)).append("\">")
                .append("<button class=\"primary\" type=\"submit\">Search</button></form>");
        if (!search.isEmpty()) {
            sb.append("<a class=\"pill\" href=\"/movements\">Clear</a>");
        }
        sb.append("</div>");

        // The hash chain is the point of this page, so it is shown here only.
        sb.append(movementTable(list, true));

        var typeOpts = new ArrayList<String[]>();
        for (MovementType t : MovementType.values()) {
            typeOpts.add(new String[]{t.name(), t.label()});
        }

        sb.append("<h2>Record a movement</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/movements/record\">")
                .append(Html.select("Product", "productId", productOpts, "", false))
                .append(Html.select("Type", "type", typeOpts, "RECEIPT", false))
                .append(Html.numberField("Quantity", "amount", "1", "1"))
                .append(Html.textField("Reference", "referenceNo", "WEB-" + LocalDate.now(), false))
                .append(Html.textField("Reason", "reason", "", false))
                .append("<button class=\"primary\" type=\"submit\">Record</button></form>");
        return sb.toString();
    }

    private static String movementTable(List<StockMovement> list, boolean showHash) {
        var sb = new StringBuilder("<div class=\"tablewrap\"><table><thead><tr><th class=\"date\">When</th><th>SKU</th>")
                .append("<th>Type</th><th class=\"num\">Change</th><th class=\"num\">Before</th>")
                .append("<th class=\"num\">After</th><th>Reference</th><th>By</th>")
                .append(showHash ? "<th>Hash</th>" : "")
                .append("</tr></thead><tbody>");
        if (list.isEmpty()) {
            sb.append("<tr><td colspan=\"").append(showHash ? 9 : 8)
                    .append("\" class=\"muted\">No movements recorded.</td></tr>");
        }
        for (StockMovement m : list) {
            sb.append("<tr><td class=\"date\">")
                    .append(m.createdAt() == null ? "—" : Html.esc(m.createdAt().format(STAMP)))
                    .append("</td><td>").append(Html.sku(m.productId()))
                    .append("</td><td>").append(Html.esc(m.type().label()))
                    .append("</td><td class=\"num\">").append(Html.esc(m.formattedDelta()))
                    .append("</td><td class=\"num\">").append(count(m.quantityBefore()))
                    .append("</td><td class=\"num\">").append(count(m.quantityAfter()))
                    .append("</td><td>").append(Html.esc(m.referenceNo()))
                    .append("</td><td>").append(Html.esc(m.createdBy()))
                    .append("</td>");
            if (showHash) {
                sb.append("<td class=\"hash\">").append(Html.esc(m.shortHash())).append("</td>");
            }
            sb.append("</tr>");
        }
        return sb.append("</tbody></table></div>").toString();
    }

    // ---------- Suppliers ----------

    public static String suppliers(List<Supplier> list, Map<String, Integer> productCounts,
                                   Supplier editing) {
        var sb = new StringBuilder();
        sb.append("<div class=\"tablewrap\"><table><thead><tr><th>ID</th><th>Name</th><th>Contact</th>")
                .append("<th>Email</th><th>Phone</th><th class=\"num\">Lead time</th>")
                .append("<th class=\"num\">SKUs</th><th></th></tr></thead><tbody>");
        if (list.isEmpty()) {
            sb.append("<tr><td colspan=\"8\" class=\"muted\">No suppliers yet.</td></tr>");
        }
        for (Supplier s : list) {
            sb.append("<tr><td>").append(Html.sku(s.id()))
                    .append("</td><td>").append(Html.esc(s.name()))
                    .append("</td><td>").append(Html.esc(s.contactName()))
                    .append("</td><td>").append(Html.esc(s.email()))
                    .append("</td><td>").append(Html.esc(s.phone()))
                    .append("</td><td class=\"num\">").append(s.leadTimeDays()).append(" days")
                    .append("</td><td class=\"num\">").append(productCounts.getOrDefault(s.id(), 0))
                    .append("</td><td><div class=\"rowactions\">")
                    .append("<a class=\"linkbtn\" href=\"/suppliers?edit=")
                    .append(Html.esc(s.id())).append("\">Edit</a>")
                    .append("<form class=\"inline\" method=\"post\" action=\"/suppliers/delete\">")
                    .append("<input type=\"hidden\" name=\"id\" value=\"").append(Html.esc(s.id())).append("\">")
                    .append("<button class=\"danger small\" type=\"submit\">Delete</button></form>")
                    .append("</div></td></tr>");
        }
        sb.append("</tbody></table></div>");

        boolean creating = editing == null;
        sb.append("<h2>").append(creating ? "Add a supplier" : "Edit " + Html.esc(editing.id())).append("</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/suppliers/save\">")
                .append("<input type=\"hidden\" name=\"creating\" value=\"").append(creating).append("\">");
        if (creating) {
            sb.append(Html.textField("Supplier ID", "id", "", true));
        } else {
            sb.append("<label>Supplier ID<input name=\"id\" value=\"").append(Html.esc(editing.id()))
                    .append("\" readonly></label>");
        }
        sb.append(Html.textField("Name", "name", creating ? "" : editing.name(), true))
                .append(Html.textField("Contact", "contactName", creating ? "" : editing.contactName(), false))
                .append(Html.textField("Email", "email", creating ? "" : editing.email(), false))
                .append(Html.textField("Phone", "phone", creating ? "" : editing.phone(), false))
                .append(Html.textField("Address", "address", creating ? "" : editing.address(), false))
                .append(Html.numberField("Lead time (days)", "leadTimeDays",
                        creating ? "7" : String.valueOf(editing.leadTimeDays()), "1"))
                .append(Html.textField("Notes", "notes", creating ? "" : editing.notes(), false))
                .append("<button class=\"primary\" type=\"submit\">")
                .append(creating ? "Add supplier" : "Save changes").append("</button>");
        if (!creating) {
            sb.append("<a class=\"linkbtn\" href=\"/suppliers\">Cancel</a>");
        }
        return sb.append("</form>").toString();
    }

    // ---------- Warehouses ----------

    public static String warehouses(List<WarehouseLocation> list, Map<String, Integer> units,
                                    Map<String, Integer> skuCounts, WarehouseLocation editing) {
        var sb = new StringBuilder();
        sb.append("<div class=\"tablewrap\"><table><thead><tr><th>ID</th><th>Name</th><th>Manager</th>")
                .append("<th>Address</th><th class=\"num\">SKUs</th><th class=\"num\">Units</th>")
                .append("<th class=\"num\">Capacity</th><th class=\"num\">Used</th><th>State</th>")
                .append("<th></th></tr></thead><tbody>");
        if (list.isEmpty()) {
            sb.append("<tr><td colspan=\"10\" class=\"muted\">No warehouses yet.</td></tr>");
        }
        for (WarehouseLocation w : list) {
            int held = units.getOrDefault(w.id(), 0);
            int pct = w.capacity() <= 0 ? 0 : (int) Math.round(held * 100.0 / w.capacity());
            sb.append("<tr><td>").append(Html.sku(w.id()))
                    .append("</td><td>").append(Html.esc(w.name()))
                    .append("</td><td>").append(Html.esc(w.managerName()))
                    .append("</td><td>").append(Html.esc(w.address()))
                    .append("</td><td class=\"num\">").append(count(skuCounts.getOrDefault(w.id(), 0)))
                    .append("</td><td class=\"num\">").append(count(held))
                    .append("</td><td class=\"num\">").append(count(w.capacity()))
                    .append("</td><td class=\"num\">").append(pct).append('%')
                    .append("</td><td>").append(Html.badge(w.active() ? "ACTIVE" : "INACTIVE"))
                    .append("</td><td><div class=\"rowactions\">")
                    .append("<a class=\"linkbtn\" href=\"/warehouses?edit=")
                    .append(Html.esc(w.id())).append("\">Edit</a>")
                    .append("<form class=\"inline\" method=\"post\" action=\"/warehouses/delete\">")
                    .append("<input type=\"hidden\" name=\"id\" value=\"").append(Html.esc(w.id())).append("\">")
                    .append("<button class=\"danger small\" type=\"submit\">Delete</button></form>")
                    .append("</div></td></tr>");
        }
        sb.append("</tbody></table></div>");

        boolean creating = editing == null;
        sb.append("<h2>").append(creating ? "Add a warehouse" : "Edit " + Html.esc(editing.id())).append("</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/warehouses/save\">")
                .append("<input type=\"hidden\" name=\"creating\" value=\"").append(creating).append("\">");
        if (creating) {
            sb.append(Html.textField("Warehouse ID", "id", "", true));
        } else {
            sb.append("<label>Warehouse ID<input name=\"id\" value=\"").append(Html.esc(editing.id()))
                    .append("\" readonly></label>");
        }
        sb.append(Html.textField("Name", "name", creating ? "" : editing.name(), true))
                .append(Html.textField("Address", "address", creating ? "" : editing.address(), false))
                .append(Html.textField("Manager", "managerName", creating ? "" : editing.managerName(), false))
                .append(Html.numberField("Capacity (units)", "capacity",
                        creating ? "1000" : String.valueOf(editing.capacity()), "1"))
                .append("<label>Active<input type=\"checkbox\" name=\"active\" value=\"on\"")
                .append(creating || editing.active() ? " checked" : "").append("></label>")
                .append("<button class=\"primary\" type=\"submit\">")
                .append(creating ? "Add warehouse" : "Save changes").append("</button>");
        if (!creating) {
            sb.append("<a class=\"linkbtn\" href=\"/warehouses\">Cancel</a>");
        }
        return sb.append("</form>").toString();
    }

    // ---------- Users ----------

    /**
     * The admin page that decides who can use the system. Every platform reads
     * the same user list, so disabling someone here locks them out of the
     * website, the desktop app and the phone at once.
     */
    public static String users(List<UserAccount> list, UserAccount me) {
        var sb = new StringBuilder();
        sb.append("<p class=\"muted\">These accounts work on all three platforms: this website, ")
                .append("the desktop software and the mobile app.</p>");
        sb.append("<div class=\"tablewrap\"><table><thead><tr><th>Username</th><th>Full name</th>")
                .append("<th>Role</th><th>State</th><th></th></tr></thead><tbody>");
        for (UserAccount u : list) {
            boolean isMe = u.username().equals(me.username());
            sb.append("<tr><td>").append(Html.esc(u.username()))
                    .append(isMe ? " <span class=\"muted\">(you)</span>" : "")
                    .append("</td><td>").append(Html.esc(u.fullName()))
                    .append("</td><td>").append(Html.badge(u.role().name()))
                    .append("</td><td>").append(Html.badge(u.active() ? "ACTIVE" : "DISABLED"))
                    .append("</td><td><div class=\"rowactions\">");
            if (!isMe) {
                sb.append(action("/users/role", u.username(),
                                "role", u.isAdmin() ? "STAFF" : "ADMIN",
                                u.isAdmin() ? "Make staff" : "Make admin", "ghost"))
                        .append(action("/users/active", u.username(),
                                "active", u.active() ? "false" : "true",
                                u.active() ? "Disable" : "Enable",
                                u.active() ? "danger" : "ghost"));
            }
            sb.append("</div></td></tr>");
        }
        sb.append("</tbody></table></div>");

        sb.append("<h2>Add a user</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/users/create\">")
                .append(Html.textField("Username", "username", "", true))
                .append(Html.textField("Full name", "fullName", "", false))
                .append("<label>Password<input type=\"password\" name=\"password\" required></label>")
                .append(Html.select("Role", "role",
                        List.of(new String[]{"STAFF", "Staff · warehouse operations"},
                                new String[]{"ADMIN", "Admin · operations and users"}),
                        "STAFF", false))
                .append("<button class=\"primary\" type=\"submit\">Create user</button>")
                .append("</form>");

        sb.append("<h2>Reset someone's password</h2>")
                .append("<form class=\"grid card\" method=\"post\" action=\"/users/password\">")
                .append(Html.select("User", "username", usernameOptions(list), me.username(), false))
                .append("<label>New password<input type=\"password\" name=\"password\" required></label>")
                .append("<button type=\"submit\">Set password</button>")
                .append("</form>")
                .append("<p class=\"muted\">Resetting a password signs that person out of every device, ")
                .append("so their phone will ask them to sign in again.</p>");

        return sb.toString();
    }

    private static List<String[]> usernameOptions(List<UserAccount> list) {
        var out = new ArrayList<String[]>();
        for (UserAccount u : list) {
            out.add(new String[]{u.username(), u.username() + " · " + u.displayName()});
        }
        return out;
    }

    /** One-button form, used for the small row actions on the users table. */
    private static String action(String path, String username, String field,
                                 String value, String label, String style) {
        return "<form class=\"inline\" method=\"post\" action=\"" + Html.esc(path) + "\">"
                + "<input type=\"hidden\" name=\"username\" value=\"" + Html.esc(username) + "\">"
                + "<input type=\"hidden\" name=\"" + Html.esc(field) + "\" value=\"" + Html.esc(value) + "\">"
                + "<button class=\"" + style + " small\" type=\"submit\">" + Html.esc(label) + "</button></form>";
    }

    // ---------- Shared ----------

    /** One money format across every page: thousands separated, two decimals. */
    private static String money(BigDecimal amount) {
        return "Tk " + String.format(Locale.US, "%,.2f", amount == null ? BigDecimal.ZERO : amount);
    }

    /** Whole numbers get the same separator, so columns line up when read. */
    private static String count(long n) {
        return String.format(Locale.US, "%,d", n);
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }
}
