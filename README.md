# Warehouse Management System (Desktop + Android + Web)

Cross-platform **Enterprise Warehouse Management System** available as native downloads for **Android**, **Windows**, **macOS**, and **Linux**, plus a **web version** served by the same Java server.

---

## Three versions, one central server

All three versions run the same Java models, business rules and SHA-256 ledger against one shared database.

| Version | Entry point | Interface |
| --- | --- | --- |
| **Desktop** | `AppFx` / `DesktopLauncher` | JavaFX |
| **Android** | `ui.MainActivity` | Material 3, local SQLite |
| **Web** | `ServerMain` → `web.WebUi` | Server-rendered HTML, no JavaScript |

The web tier is written entirely in Java: `web/Html.java` builds the markup and holds the stylesheet as a string constant, and every action is a plain form POST followed by a redirect. There are no template files and nothing executes in the browser.

### Automatic connection (no QR scan)

The Android app finds a server by itself, trying in order:

1. the server it used last time
2. the hosted central server (`data/SyncConfig.CLOUD_BASE_URL`)
3. a workstation on the same Wi-Fi, found by UDP broadcast on port 8099

A probe must carry the shared pairing key before the desktop replies with its address. The QR scanner and manual setup panel remain as a fallback if discovery is blocked.

Finding a server is separate from being allowed in: see **Accounts and sign-in** below.

### Works offline, syncs later

Every write on the phone is saved to local SQLite **and** appended to an `outbox` queue. A missing network never fails a write. When a connection returns — on launch, on reconnect, or on demand — the queue is replayed to the server oldest-first, and only once it fully drains is a fresh snapshot pulled.

That ordering matters: pulling a snapshot replaces the local tables, so pulling while writes are still queued would discard changes the server has never seen.

Each queued operation carries a client-generated `opId`. The server records applied ids in `sync_applied_ops`, so a phone that loses signal mid-push can safely send the batch again without double-counting stock.

Auto-Pilot is deliberately online-only: it plans across the whole warehouse and raises purchase orders, so replaying it later could order stock twice.

### Accounts and sign-in

All three platforms sign in against one `users` table, so whichever server owns the database decides who may use the system. Nothing opens until somebody signs in — not the website, not the desktop app, not the phone.

| Piece | Where it lives | What it does |
| --- | --- | --- |
| `model/PasswordHash` | server + a matching copy in the Android app | Salted PBKDF2-HMAC-SHA256. Passwords are never stored or sent in readable form |
| `model/AuthService` | server | Checks a password, issues a session token into `auth_sessions`, and manages accounts |
| `POST /api/login` | server | The only endpoint that takes a password; returns the session token the apps send as `X-Warehouse-Token` |
| `/users` | website | Administrator page: create users, reset passwords, promote to admin, disable accounts |

Two roles. **ADMIN** can do everything including user management; **STAFF** can run every warehouse operation but cannot manage users. Disabling an account deletes its sessions, so a lost phone loses access immediately, and changing a password signs that person's other devices out.

The operator recorded against a stock movement or a fulfilled order is taken from the session, never from the request body. A phone cannot claim to be somebody else by editing its JSON.

Signing in offline works because the first sign-in for an account has to reach a server: at that moment the phone stores a salted hash of the password. After that the same person can sign in with no network, keep working, and the outbox uploads when a server is back.

The device pairing key (`WAREHOUSE_TOKEN`) is now only used by Wi-Fi discovery, to prove a probe came from this app. It grants no access to data, so the QR code on the desktop's Security panel carries just the server address.

See **[DEPLOY.md](DEPLOY.md)** for hosting the central server for free.

---

## Downloads (GitHub Releases)

Download pre-built packages for your platform from the repository's **[Releases](../../releases)** page (built automatically by [`.github/workflows/release.yml`](.github/workflows/release.yml)):

| Platform | Package | Notes |
| --- | --- | --- |
| **Android** | `WarehouseManagement-Android.apk` | Standalone offline Material 3 Android app (`minSdk 26` / Android 8.0+) with local SQLite |
| **Windows** | `WarehouseManagement-Windows-x64.zip` (and `.msi`) | Self-contained `jpackage` desktop app (includes Java + JavaFX runtime) |
| **macOS** | `WarehouseManagement-macOS.dmg` | Self-contained macOS `.app` disk image |
| **Linux** | `WarehouseManagement-Linux-x64.deb` & `.tar.gz` | Debian/Ubuntu package and portable Linux bundle |

> **First-time GitHub Release setup:** After pushing this repo to GitHub, either push a tag (`git tag v1.0.0 && git push origin v1.0.0`) or open **Actions → Cross-Platform Release Builds → Run workflow** to generate all 4 platform downloads on the Releases page.

---

## Key Features (Desktop & Android)

- **Executive Overview:** Live KPIs (Total SKUs, Units, Retail Valuation in `Tk`, Low Stock, Expired, Pending Orders), Stock Health charts, and Warehouse Capacity utilization.
- **Warehouse Twin:**
  - *Desktop:* Interactive 3D JavaFX `SubScene` rack & bin explorer with AGV route simulation.
  - *Android:* Touch-interactive Zone A–D Floor Twin canvas with bin inspection sheets (`+10 Restock`, `Write Off`, `Inspect in Inventory`).
- **Inventory & Barcode/QR Scanner:** Full SKU CRUD, expiry/low-stock filtering, CSV export, and handheld barcode/QR lookup (camera + manual fallback on Android; embedded HTTP client on desktop).
- **Inbound & Outbound Orders:** Multi-line Purchase Orders (`PURCHASE`) and Outbound Dispatches (`DISPATCH`) with atomic stock updates and expired-SKU dispatch warnings.
- **Tamper-Evident SHA-256 Stock Ledger:** Every receipt, dispatch, adjustment, return, write-off, and transfer is cryptographically hash-chained (`prev_hash` → `entry_hash`) with one-tap chain verification.
- **Smart Ops & Forecast Lab:**
  - ABC Pareto classification + EOQ sizing
  - 0/1 Knapsack Dynamic Programming restock optimizer
  - Nearest-Neighbor + 2-Opt pick-route optimizer
  - 500-trial Monte Carlo demand & supply-crisis simulator (`P10 / P50 / P90` bands)
  - Autonomous Auto-Pilot (FEFO expired quarantine + EOQ Purchase Orders)
- **Security Radar & Warehouse Copilot:** Statistical Z-score dispatch anomaly detection, natural-language Copilot commands, and optional LAN HTTP sync between the Android app and desktop `WarehouseHttpServer`.

---

## Database Modes (Desktop)

1. **Embedded Offline Mode (Default Fallback):** When running downloaded desktop packages without MariaDB/MySQL installed, the app automatically initializes an embedded file-backed **H2 database** (`~/.warehouse-management/warehouse-db`) in MySQL compatibility mode and seeds the demo dataset on first launch.
2. **MariaDB / MySQL Mode:** If MariaDB/MySQL is running locally on `localhost:3306/warehouse` (or configured via `DB_URL`, `DB_USER`, `DB_PASS`), the desktop app connects to it automatically. Set `DB_FORCE_MYSQL=true` to disable the H2 fallback.
3. **Cloud PostgreSQL Mode:** Point `DB_URL` at a `jdbc:postgresql://…` address and the same code runs against hosted Postgres, which is how the central server shares one database with all three versions. `Database.upsertSuffix()` emits the right upsert syntax per dialect, so the models contain no vendor-specific SQL.

---

## Building Locally

### Desktop (Java 25 + Maven)
```bash
mvn test
mvn javafx:run
```

### Android (`android/`)
Open `android/` in Android Studio or build with Gradle (JDK 17 + Android SDK 35):
```bash
gradle -p android testDebugUnitTest assembleDebug
```

### Web version / central server
Runs headless, no JavaFX. With no `DB_URL` set it uses the local H2 file, so this is safe against demo data:
```bash
mvn -DskipTests package
mkdir -p /tmp/wh && cp target/warehouse-management-*.jar /tmp/wh/warehouse-server.jar
cp -r target/app-libs/libs /tmp/wh/libs
cd /tmp/wh && PORT=8085 WAREHOUSE_TOKEN=LOCALTEST ADMIN_PASSWORD=localadmin123 \
  java -cp "warehouse-server.jar:libs/*" ServerMain
```
Then open <http://127.0.0.1:8085>.
