import model.Database;
import model.OrderModel;
import model.ProductModel;
import model.StockMovementModel;
import model.SupplierModel;
import model.WarehouseHttpServer;
import model.WarehouseModel;
import web.WebUi;

/**
 * Entry point for the central server: the same REST API the phone and desktop
 * use, plus the website, with no JavaFX so it can run on a plain hosted
 * container. Everything is configured through environment variables.
 *
 *   PORT             port to listen on (the host usually sets this)
 *   DB_URL           e.g. jdbc:postgresql://host/db?sslmode=require
 *   DB_USER, DB_PASS database credentials
 *   WAREHOUSE_TOKEN  device pairing key used by Wi-Fi discovery
 *   ADMIN_USER       first administrator's username (default "admin")
 *   ADMIN_PASSWORD   first administrator's password, set this before going live
 *
 * Everyone else signs in with an account an administrator creates on the
 * website, so no password is ever compiled into the desktop app or the APK.
 */
public final class ServerMain {

    private ServerMain() {
    }

    public static void main(String[] args) throws InterruptedException {
        Database db = new Database();
        var products = new ProductModel(db);
        var orders = new OrderModel(db);
        var movements = new StockMovementModel(db);
        var suppliers = new SupplierModel(db);
        var warehouses = new WarehouseModel(db);

        var server = new WarehouseHttpServer(db, products, orders, movements,
                suppliers, warehouses, ServerMain::logApi, null);

        int port = intEnv("PORT", 8085);
        // Bind on all interfaces: the host routes outside traffic to this container.
        int actualPort = server.start(port, true);

        // Same sign-in service as the REST API, so one account works everywhere.
        new WebUi(db, server.getAuth(), products, orders, movements, suppliers, warehouses, null)
                .register(server);

        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));

        System.out.println("-".repeat(58));
        System.out.println("Warehouse central server");
        System.out.println("  listening on   : http://0.0.0.0:" + actualPort);
        System.out.println("  database       : " + db.modeLabel());
        System.out.println("  pairing key    : " + server.getAccessToken());
        System.out.println("  accounts       : " + describeAccounts(server));
        System.out.println("  website        : /");
        System.out.println("  uptime probe   : /healthz");
        System.out.println("-".repeat(58));

        // Nothing else to do on the main thread; the HTTP server has its own pool.
        Thread.currentThread().join();
    }

    private static String describeAccounts(WarehouseHttpServer server) {
        try {
            int count = server.getAuth().getAll().size();
            String warning = server.getAuth().isUsingDefaultAdminPassword()
                    ? " - WARNING: default admin password, set ADMIN_PASSWORD"
                    : "";
            return count + " user(s), managed at /users" + warning;
        } catch (RuntimeException e) {
            return "unavailable: " + e.getMessage();
        }
    }

    private static void logApi(WarehouseHttpServer.ApiLogEntry entry) {
        System.out.printf("%s  %-6s %-22s %d  %s%n",
                entry.time(), entry.method(), entry.path(), entry.status(), entry.detail());
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return (value != null && !value.isBlank()) ? value.trim() : fallback;
    }

    private static int intEnv(String key, int fallback) {
        try {
            return Integer.parseInt(env(key, String.valueOf(fallback)));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
