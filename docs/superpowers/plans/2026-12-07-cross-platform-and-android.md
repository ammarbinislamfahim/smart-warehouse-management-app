# Cross-Platform Desktop & Standalone Android Warehouse Management System Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Convert the Warehouse Management System into a standalone native Android application (`.apk`), add an automatic embedded H2 fallback + native `jpackage` packaging for Windows, macOS, and Linux desktop builds, and configure GitHub Actions to publish downloadable artifacts for all four platforms.

**Architecture:** Keep the Java 25 + JavaFX 21 desktop application (`pom.xml`, `src/main/java/`) compatible with MariaDB/MySQL while falling back automatically to an embedded file-backed H2 database when localhost MySQL/MariaDB is unavailable. Build a standalone native Android Gradle application in `android/` (`minSdk 26`, `targetSdk 35`, Java 17, Material 3, local SQLite) that mirrors the exact domain models, SHA-256 hash-chained stock ledger, and pure-Java optimization/simulation engines, then automate Windows, macOS, Linux, and signed Android APK builds via GitHub Actions Releases.

**Tech Stack:** OpenJDK 25, JavaFX 21.0.5, Maven, H2 Database (MySQL mode), MySQL Connector/J 8.4.0, JUnit 4/5, Android Gradle Plugin 8.x, Material Components for Android, SQLite, ZXing Android Embedded, GitHub Actions (`jpackage`, `setup-gradle`, `softprops/action-gh-release`).

**Spec:** `docs/superpowers/specs/2026-12-07-cross-platform-and-android-design.md`

## Global Constraints

- Preserve existing `mvn javafx:run`, `mvn exec:java`, and MariaDB workflows (`run.sh`, `start-warehouse.sh`).
- Desktop DB fallback: strict when non-default `DB_URL` or `DB_FORCE_MYSQL=true` is set; otherwise try localhost MySQL/MariaDB with configured `DB_USER`/`DB_PASS` before falling back to embedded H2 at `~/.warehouse-management/warehouse-db`.
- Android must run completely standalone offline with local SQLite (`WarehouseDbHelper`), `applicationId = "com.example.warehouse"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, Java 17.
- Exact parity for `MovementType` (`RECEIPT`, `DISPATCH`, `ADJUSTMENT`, `RETURN`, `EXPIRED_WRITEOFF`, `TRANSFER`), SHA-256 `entry_hash` payload (`prevHash|sku|type|delta|before|after|ref|reason|operator`), and order fulfillment validation (`quantityAfter >= 0`).
- Android LAN HTTP Sync is strictly an optional remote handheld scanner client (`POST /api/scan`, `GET /api/health`, `GET /api/analytics`); desktop `WarehouseHttpServer` defaults to `127.0.0.1` with an explicit LAN (`0.0.0.0`) toggle.
- Release APKs must be signed so users/instructors can install `WarehouseManagement-Android.apk` directly on Android devices.

## Review Focus

1. **H2 MySQL-mode SQL compatibility:** Existing `ON DUPLICATE KEY UPDATE`, `SELECT ... FOR UPDATE`, `ESCAPE '\\'`, and `DATE`/`TIMESTAMP` queries in `*Model.java` must execute without SQL syntax or case-sensitivity errors under H2 (`MODE=MySQL;DATABASE_TO_LOWER=TRUE`). -> Pinned by `H2FallbackIntegrationTest` in Task 1.
2. **Database auth failure vs unreachable server:** Launching desktop with `DB_USER`/`DB_PASS` when MariaDB is stopped or rejects auth must not silently crash or lock out local MariaDB users. -> Pinned by `DatabaseFallbackTest` in Task 1.
3. **SHA-256 ledger chain continuity across seed and runtime moves:** Android SQLite demo seed and runtime `recordMovement` / `fulfillOrder` / `AutoPilot` must produce a contiguous genesis-linked chain passing `verifyLedgerIntegrity()`. -> Pinned by Task 3 ledger integrity test.
4. **Concurrent/invalid dispatch & expired-SKU handling:** Dispatching more units than available must fail atomically without modifying stock or breaking the hash chain; dispatching expired SKUs must surface a clear warning. -> Pinned by Task 3 & Task 5 order fulfillment tests.
5. **Emulator / headless camera absence:** Tapping Barcode Scan on an emulator without camera hardware or with denied `CAMERA` permission must fall back cleanly to manual SKU input without crashing. -> Pinned by Task 5 scanner fallback verification.

---

### Task 1: Git Initialization, Embedded H2 Fallback, & Desktop LAN/Packaging Support

**Files:**
- Create: `.gitignore`
- Create: `src/main/java/model/H2DemoSeeder.java`
- Create: `src/test/java/model/H2FallbackIntegrationTest.java`
- Modify: `pom.xml`
- Modify: `src/main/java/model/Database.java`
- Modify: `src/main/java/model/WarehouseHttpServer.java`
- Modify: `src/main/java/view/SecurityApiView.java`
- Modify: `src/main/java/controller/SecurityApiController.java`
- Modify: `src/main/java/view/AppShellView.java`
- Modify: `src/main/java/controller/AppFxController.java`

**Interfaces:**
- Consumes: Existing `ProductModel`, `OrderModel`, `StockMovementModel`, `SupplierModel`, `WarehouseModel`, `WarehouseHttpServer`.
- Produces:
  - `Database(String url, String user, String pass)` and `Database()` with automatic localhost MySQL -> embedded H2 fallback.
  - `Database.modeLabel(): String` (`"MariaDB/MySQL"` or `"Embedded H2 (Offline)"`).
  - `Database.forH2Path(Path dbFile): Database` for deterministic testing.
  - `WarehouseHttpServer.start(int preferredPort, boolean allowLan): int` (existing `start(int)` delegates with `false`).

- [ ] **Step 1: Initialize Git and create `.gitignore`**

Run `git init -b main` and add `.gitignore` excluding `target/`, `android/.gradle/`, `android/build/`, `android/app/build/`, `.idea/`, `*.iml`, `*.db`, `*.mv.db`, `*.trace.db`, `.DS_Store`.

- [ ] **Step 2: Write failing integration test `src/test/java/model/H2FallbackIntegrationTest.java`**

Assert that `Database.forH2Path(tempPath)` initializes all 6 tables + demo rows (`3` warehouses, `4` suppliers, `15` products, `4` orders), `StockMovementModel.verifyLedgerIntegrity().valid()` is `true`, `ProductModel.save(...)` upsert works, `OrderModel.fulfillOrder(...)` updates stock & ledger atomically, and `WarehouseModel`/`SupplierModel` search with `LIKE ... ESCAPE '\\'` succeeds.

- [ ] **Step 3: Run test to verify it fails**

Run: `mvn test -Dtest=H2FallbackIntegrationTest` (expected FAIL: `forH2Path` and H2 dependency do not exist yet).

- [ ] **Step 4: Add H2 dependency and packaging plugins to `pom.xml`**

Add `com.h2database:h2:2.3.232` to `dependencies`, add `maven-dependency-plugin` (`copy-dependencies` to `target/app-libs`) and `maven-jar-plugin` (`mainClass=AppFx`) so GitHub Actions `jpackage` can package `target/warehouse-management-*.jar` + `target/app-libs` cleanly on Windows, macOS, and Linux.

- [ ] **Step 5: Implement `H2DemoSeeder.java` and update `Database.java`**

- Create `H2DemoSeeder.initializeIfEmpty(Connection c)` creating the 6 tables (H2 MySQL-mode compatible) and seeding the exact demo warehouses, suppliers, products (with `LocalDate.now()` relative offsets matching `setup-demo.sql`), orders, order items, and genesis-linked SHA-256 stock movements.
- Update `Database`:
  - Expose `forH2Path(Path path)` and `modeLabel()`.
  - When `DB_URL` is unset or equals `jdbc:mysql://localhost:3306/warehouse` and `DB_FORCE_MYSQL` is not `"true"`: try configured user/pass; if localhost TCP/MySQL is unreachable, resolve embedded H2 at `Path.of(System.getProperty("user.home"), ".warehouse-management", "warehouse-db")`, auto-run `H2DemoSeeder.initializeIfEmpty`, and set mode label `"Embedded H2 (Offline)"`.

- [ ] **Step 6: Add optional LAN bind toggle (`0.0.0.0` vs `127.0.0.1`) and DB mode indicator**

- Update `WarehouseHttpServer.start(int preferredPort, boolean allowLan)` (bind `0.0.0.0` when `allowLan == true`, else `127.0.0.1`) and expose `isLanEnabled()` + display local LAN IP hint when enabled.
- Add `lanToggleCheck` (`CheckBox("Allow LAN devices (0.0.0.0)")`) in `SecurityApiView` and wire restart in `SecurityApiController`.
- Update `AppShellView.setDbStatus(boolean connected, String label)` and `AppFxController.reloadAll()` to display `db.modeLabel()`.

- [ ] **Step 7: Run tests and verify pass**

Run `mvn test` and check all existing tests + `H2FallbackIntegrationTest` pass, then commit Task 1.

---

### Task 2: Android Project Scaffold, Domain Models, and Pure-Java Algorithms (`android/`)

**Files:**
- Create: `android/settings.gradle`, `android/build.gradle`, `android/gradle.properties`, `android/gradle/wrapper/gradle-wrapper.properties`, `android/gradlew`, `android/gradlew.bat`
- Create: `android/app/build.gradle`, `android/app/proguard-rules.pro`, `android/app/src/main/AndroidManifest.xml`
- Create: `android/app/src/main/res/values/colors.xml`, `values/themes.xml`, `values-night/themes.xml`, `values/strings.xml`, `drawable/ic_launcher_foreground.xml`, `mipmap-anydpi-v26/ic_launcher.xml`
- Create: `android/app/src/main/java/com/example/warehouse/model/Product.java`, `Supplier.java`, `WarehouseLocation.java`, `Order.java`, `OrderItem.java`, `StockMovement.java`
- Create: `android/app/src/main/java/com/example/warehouse/model/WarehouseAlgorithms.java`, `WarehouseSimulation.java`, `AutoPilotEngine.java`, `CsvExporter.java`
- Test: `android/app/src/test/java/com/example/warehouse/model/AlgorithmsAndSimulationTest.java`

**Interfaces:**
- Produces:
  - Pure-Java 17 immutable model classes (`Product`, `Supplier`, `WarehouseLocation`, `Order`, `OrderItem`, `StockMovement`, `MovementType`, `OrderType`, `OrderStatus`).
  - `WarehouseAlgorithms.analyzeAbcAndEoq(...)`, `planRestockKnapsack(...)`, `optimizePickRoute(...)`, `levenshtein(...)`, `fuzzyMatchScore(...)`.
  - `WarehouseSimulation.simulateForecast(...)`, `detectAnomalies(...)`, `parseCopilotCommand(...)`.
  - `AutoPilotEngine.evaluate(...)` (producing quarantine & auto-PO plans/actions against repository interfaces).
  - `CsvExporter.productsToCsv(...)`, `ordersToCsv(...)`, `movementsToCsv(...)`.

- [ ] **Step 1: Scaffold Android Gradle project and Material 3 theme resources**

Configure `compileSdk 35`, `minSdk 26`, `targetSdk 35`, Java 17, Material (`com.google.android.material:material:1.12.0`), AppCompat, ConstraintLayout, RecyclerView, CardView, `com.journeyapps:zxing-android-embedded:4.3.0`, and JUnit 4 (`junit:junit:4.13.2`). Include `ic_launcher` vector icon matching desktop brand palette (`#1e3a8a` / `#0f766e`) and Light/Dark Material 3 themes.

- [ ] **Step 2: Create failing JVM unit test `AlgorithmsAndSimulationTest.java`**

Test ABC Pareto sum (~100%), EOQ > 0, DP knapsack stays within budget, 2-opt pick route <= naive meters, Monte Carlo `ForecastResult` produces P10 <= P50 <= P90, `parseCopilotCommand` recognizes `"restock P007 10"`, `"route"`, `"verify ledger"`, `"budget 15000"`, and `MovementType` enum contains all 6 values.

- [ ] **Step 3: Port domain models (`Product`, `Supplier`, `WarehouseLocation`, `Order`, `OrderItem`, `StockMovement`) for Java 17**

Ensure exact `MovementType` enum (`RECEIPT`, `DISPATCH`, `ADJUSTMENT`, `RETURN`, `EXPIRED_WRITEOFF`, `TRANSFER`), `OrderStatus`, `OrderType`, and helper methods (`isExpired()`, `isExpiringSoon()`, `isLowStock()`, `stockValue()`, `marginPercent()`, `status()`, `stockHealth()`).

- [ ] **Step 4: Port `WarehouseAlgorithms`, `WarehouseSimulation`, `AutoPilotEngine`, and `CsvExporter`**

Keep identical algorithm math, Z-score anomaly detection, and Copilot NLP intent parser.

- [ ] **Step 5: Verify compilation/tests (via `javac` / Gradle if available, or CI check) and commit Task 2**

---

### Task 3: Android Local SQLite Persistence, SHA-256 Hash Chain, & Repositories

**Files:**
- Create: `android/app/src/main/java/com/example/warehouse/data/WarehouseDbHelper.java`
- Create: `android/app/src/main/java/com/example/warehouse/data/HashChain.java`
- Create: `android/app/src/main/java/com/example/warehouse/data/WarehouseRepository.java`
- Test: `android/app/src/test/java/com/example/warehouse/data/HashChainAndLedgerTest.java`

**Interfaces:**
- Consumes: Task 2 models (`Product`, `Supplier`, `WarehouseLocation`, `Order`, `OrderItem`, `StockMovement`).
- Produces:
  - `HashChain.GENESIS_HASH`, `HashChain.computeEntryHash(...)`, `HashChain.verifyChain(List<StockMovement>)`.
  - `WarehouseDbHelper(Context)` with `resetDemoData()`.
  - `WarehouseRepository(Context)`:
    - `getAllProducts()`, `searchProducts(query, filter)`, `saveProduct(Product)`, `deleteProduct(String id)`, `transferWarehouse(...)`
    - `getAllOrders()`, `saveOrder(Order)`, `fulfillOrder(String orderId, String operator)`, `cancelOrder(String orderId)`
    - `getRecentMovements(int limit)`, `getAllMovementsChronological()`, `recordMovement(...)`, `verifyLedgerIntegrity()`
    - `getAllSuppliers()`, `saveSupplier(Supplier)`, `deleteSupplier(String id)`
    - `getAllWarehouses()`, `saveWarehouse(WarehouseLocation)`, `deleteWarehouse(String id)`, `getUnitsByWarehouse()`
    - `runAutoPilot(boolean executeAutoPo, boolean quarantineExpired)`
    - `resetDemoData()`

- [ ] **Step 1: Write `HashChainAndLedgerTest.java` covering SHA-256 chain parity & tamper detection**

Assert that `HashChain.computeEntryHash(...)` produces the exact 64-char SHA-256 hex digest matching desktop `StockMovementModel.computeEntryHash`, `verifyChain` detects modified delta/prevHash, and `computeSignedDelta` validates `RECEIPT`/`RETURN` > 0, `DISPATCH`/`EXPIRED_WRITEOFF` > 0 (yields negative), `ADJUSTMENT` != 0, `TRANSFER` == 0.

- [ ] **Step 2: Implement `HashChain.java` and `WarehouseDbHelper.java`**

- Create all 6 SQLite tables with `PRAGMA foreign_keys=ON`.
- Seed the exact 3 warehouses (`WH-DHAKA`, `WH-CTG`, `WH-GZP`), 4 suppliers (`SUP-01`..`SUP-04`), 15 products (`P001`..`P015`) with relative dates, 4 orders (`PO-2026-101`, `PO-2026-102`, `SO-2026-201`, `SO-2026-202`) + order items, and genesis-linked SHA-256 stock movements.
- Support `resetDemoData()` inside a SQLite transaction.

- [ ] **Step 3: Implement `WarehouseRepository.java`**

Use `SQLiteDatabase.beginTransaction()` / `setTransactionSuccessful()` for `recordMovement`, `transferWarehouse`, `fulfillOrder` (validating `quantityAfter >= 0` and attaching expired-SKU check metadata via `hasExpiredItems(Order)`), and `runAutoPilot`.

- [ ] **Step 4: Run unit tests / commit Task 3**

---

### Task 4: Android Shell, Light/Dark Theme, Overview Dashboard, & Interactive Floor Twin

**Files:**
- Create: `android/app/src/main/java/com/example/warehouse/ui/MainActivity.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/overview/OverviewFragment.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/twin/FloorTwinFragment.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/twin/FloorTwinCanvasView.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/overview/StockChartsView.java`
- Create: XML layouts & menus (`activity_main.xml`, `fragment_overview.xml`, `fragment_floor_twin.xml`, `bottom_sheet_bin.xml`, `menu/bottom_nav.xml`, `menu/drawer_nav.xml`, `menu/top_app_bar.xml`)

**Interfaces:**
- Consumes: `WarehouseRepository`, `WarehouseAlgorithms`, `WarehouseSimulation`.
- Produces: `MainActivity.navigateToSection(NavSection section, String focusSku)` and `MainActivity.refreshAll()` for child fragments and Copilot.

- [ ] **Step 1: Build `MainActivity` with Material 3 Toolbar, BottomNav, Drawer, Theme toggle, CSV Export Share Sheet, and Demo Reset confirmation**
- [ ] **Step 2: Build `OverviewFragment` and `StockChartsView`** (KPI cards in `Tk`, health breakdown bar, warehouse capacity bars, quick Auto-Pilot / Copilot triggers).
- [ ] **Step 3: Build `FloorTwinFragment` and touch-interactive `FloorTwinCanvasView`** (Zones A–D rack/bin map colored by Healthy/Low Stock/Expiring/Expired, tap bin -> `BottomSheetDialog` with `+10 Restock`, `Write Off Expired`, and `Inspect in Inventory`).
- [ ] **Step 4: Commit Task 4**

---

### Task 5: Android Inventory (+ Barcode Scanner), Orders, Stock Ledger, & Partners Screens

**Files:**
- Create: `android/app/src/main/java/com/example/warehouse/ui/inventory/InventoryFragment.java`, `ProductAdapter.java`, `ProductFormDialog.java`, `ScannerLookupDialog.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/orders/OrdersFragment.java`, `OrderAdapter.java`, `CreateOrderDialog.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/ledger/LedgerFragment.java`, `MovementAdapter.java`, `RecordMovementDialog.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/partners/PartnersFragment.java`, `SupplierDialog.java`, `WarehouseDialog.java`
- Create: Corresponding Material 3 XML layouts (`fragment_inventory.xml`, `item_product.xml`, `dialog_product.xml`, `dialog_scanner.xml`, `fragment_orders.xml`, `item_order.xml`, `dialog_order.xml`, `fragment_ledger.xml`, `item_movement.xml`, `dialog_movement.xml`, `fragment_partners.xml`, `item_partner.xml`).

**Interfaces:**
- Consumes: `WarehouseRepository`, `MainActivity.refreshAll()`, `MainActivity.navigateToSection(...)`.

- [ ] **Step 1: Implement `InventoryFragment` + Add/Edit/Delete Product + Quick Stock Adjustment + Manual/ZXing Camera Scanner (`ScannerLookupDialog`)**

When user taps Camera Scan, launch `ScanContract` (ZXing); if camera unavailable or permission denied, show Snackbar and focus manual SKU dropdown/input cleanly.

- [ ] **Step 2: Implement `OrdersFragment` + `CreateOrderDialog` + Fulfill (with expired-item confirmation dialog if applicable) & Cancel**
- [ ] **Step 3: Implement `LedgerFragment` + SHA-256 Chain Verification Banner + Type Filter + Record Movement Dialog**
- [ ] **Step 4: Implement `PartnersFragment` (Tabbed Suppliers & Warehouses CRUD)**
- [ ] **Step 5: Commit Task 5**

---

### Task 6: Android Smart Ops, Forecast Lab, Security & LAN Sync, and Copilot

**Files:**
- Create: `android/app/src/main/java/com/example/warehouse/ui/smartops/SmartOpsFragment.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/forecast/ForecastFragment.java`, `ForecastFanChartView.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/security/SecuritySyncFragment.java`, `LanHttpClient.java`
- Create: `android/app/src/main/java/com/example/warehouse/ui/copilot/CopilotBottomSheet.java`
- Create: Corresponding XML layouts (`fragment_smart_ops.xml`, `fragment_forecast.xml`, `fragment_security_sync.xml`, `bottom_sheet_copilot.xml`).

**Interfaces:**
- Consumes: `WarehouseRepository`, `WarehouseAlgorithms`, `WarehouseSimulation`, `AutoPilotEngine`, `MainActivity`.

- [ ] **Step 1: Implement `SmartOpsFragment`** (ABC/EOQ list, DP Knapsack restock budget planner, 2-opt Pick Route for pending dispatch orders, Auto-Pilot runner).
- [ ] **Step 2: Implement `ForecastFragment` + `ForecastFanChartView`** (SKU selector, demand surge % & supplier delay sliders, Monte Carlo P10/P50/P90 fan chart + stockout probability).
- [ ] **Step 3: Implement `SecuritySyncFragment` + `LanHttpClient`** (Z-score anomaly radar cards + SHA-256 integrity verify + optional LAN HTTP Scanner calling `GET /api/health`, `GET /api/analytics`, `POST /api/scan` on user-entered desktop `http://<ip>:8085`).
- [ ] **Step 4: Implement `CopilotBottomSheet`** (Natural-language command input executing `WarehouseSimulation.parseCopilotCommand` intents: navigate, query SKUs, stock move, DP restock, pick route, verify integrity, open scanner).
- [ ] **Step 5: Commit Task 6**

---

### Task 7: GitHub Actions Workflows (Windows, macOS, Linux, Android Releases) & `README.md`

**Files:**
- Create: `.github/workflows/ci.yml`
- Create: `.github/workflows/release.yml`
- Create: `README.md`

**Interfaces:**
- Produces:
  - Automated CI build & test verification on push/PR to `main`.
  - Automated GitHub Release publishing on tag `v*` and manual `workflow_dispatch`:
    - `WarehouseManagement-Windows-x64.zip` (plus `.msi` if WiX succeeds)
    - `WarehouseManagement-macOS.dmg` (or `.zip` fallback)
    - `WarehouseManagement-Linux-x64.deb` + `WarehouseManagement-Linux-x64.tar.gz`
    - `WarehouseManagement-Android.apk` (signed with deterministic/CI keystore via `apksigner` or Gradle `signingConfig`)

- [ ] **Step 1: Write `.github/workflows/ci.yml`**

Job 1 (`desktop-test`): `ubuntu-latest`, Temurin JDK 25, `mvn test package`.  
Job 2 (`android-test`): `ubuntu-latest`, Temurin JDK 17, `gradle/actions/setup-gradle@v4` (Gradle 8.10.2), `./gradlew testDebugUnitTest assembleDebug` (or `gradle testDebugUnitTest assembleDebug`).

- [ ] **Step 2: Write `.github/workflows/release.yml`**

Trigger on `push: tags: ['v*']` and `workflow_dispatch` (with optional `tag_name` input).  
4 build jobs (`build-linux`, `build-windows`, `build-macos`, `build-android`) + 1 `publish-release` job using `softprops/action-gh-release@v2` attaching all 4 platform deliverables.
- Desktop jobs run `mvn -B package -DskipTests`, copy `target/warehouse-management-*.jar` + `target/app-libs/*` into staging input, and run `jpackage` with icon/app metadata (`--main-jar`, `--main-class AppFx`, `--add-modules` or non-modular classpath jar + `--java-options` `--enable-native-access=javafx.graphics --sun-misc-unsafe-memory-access=allow`).
- Android job builds `assembleRelease`, signs APK cleanly with `keytool` + `apksigner` (or release signing config) into `WarehouseManagement-Android.apk`.

- [ ] **Step 3: Write `README.md`**

Include feature summary, GitHub Releases download table for Windows / macOS / Linux / Android, instructions for pushing/triggering a release, MariaDB vs Embedded H2 behavior, and Android architecture summary.

- [ ] **Step 4: Run final local verification (`mvn` compile/tests, git status check) and commit Task 7**
