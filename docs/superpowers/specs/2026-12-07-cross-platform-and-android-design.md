# Cross-Platform Desktop & Standalone Android Warehouse Management System Design

**Date:** 2026-12-07  
**Project:** Warehouse Management System (`com.example:warehouse-management`)

## 1. Intent & Why

This project is an existing Java 25 + JavaFX 21 Warehouse Management System backed by MariaDB/MySQL. Per academic/coursework requirements, the software must be:
1. **Converted into a standalone Android application** so an instructor or user can install and run the full system directly on an Android phone/emulator with zero desktop server dependency.
2. **Published to a GitHub repository** with automated, downloadable application packages for **Windows, macOS, Linux, and Android**.

## 2. Goals, Non-Goals & Anti-Goals

### Goals
- **Standalone Android App (`android/`):** Build a native Android application (`.apk`) with its own local SQLite database pre-seeded with the demo dataset (`setup-demo.sql` equivalents), supporting all core warehouse modules, algorithms, and tamper-evident SHA-256 ledger locally offline.
- **Zero-Setup Desktop Downloads (Windows, macOS, Linux):** Keep full compatibility with MariaDB/MySQL while adding an automatic **embedded H2 database fallback** so downloaded desktop builds launch and run immediately without requiring users to install MariaDB first.
- **Automated GitHub Releases:** Provide GitHub Actions workflows (`.github/workflows/`) that build and attach downloadable artifacts for Windows, macOS, Linux, and Android to GitHub Releases.
- **Clean Git Repository:** Initialize Git with proper `.gitignore`, documentation (`README.md`), and reproducible local + CI build scripts.

### Non-Goals
- Publishing to Google Play Store, Apple App Store, or Microsoft Store (or purchasing commercial EV/Apple Developer signing certificates).
- Multi-tenant cloud backend or user authentication/RBAC.
- Porting the desktop JavaFX 3D `SubScene` engine via Gluon/GraalVM Native Image; Android will instead provide a responsive, touch-friendly interactive 2D Warehouse Rack & Bin Floor Twin canvas.

### Anti-Goals
- Building a thin WebView wrapper or a remote-only scanner client that fails when no PC server is running.
- Distributing desktop packages that crash on launch when MariaDB/MySQL is absent.
- Breaking the existing `mvn javafx:run` / `mvn exec:java` / MariaDB workflow on the developer's Linux workstation.

## 3. Constraints

- **Local Toolchain:** The current workstation has OpenJDK 25, Maven, `git`, and `/usr/lib/android-sdk/platform-tools`, but does not have full Android SDK build-tools/platforms installed locally, nor `gh` CLI or Git credentials/SSH keys configured.
- **CI Execution:** Full Android APK compilation and cross-platform `jpackage` builds for Windows and macOS will run on GitHub Actions (`windows-latest`, `macos-latest`, `ubuntu-latest`), while desktop Java compilation/unit tests and structural checks can be verified locally.
- **GitHub Push:** Pushing to GitHub requires the user's target GitHub repository URL and git authentication (PAT or SSH key) when ready.

## 4. Approaches Considered

### Approach 1 (Selected): Native Android App + Enhanced JavaFX Desktop + GitHub Actions Releases
- Keep and enhance the Java 25 + JavaFX 21 desktop application for Windows, macOS, and Linux (adding H2 embedded fallback and `jpackage` packaging).
- Build a dedicated native Android Gradle module (`android/`) using Android SDK + Material 3 + local SQLite, reusing/mirroring the exact domain models, SHA-256 hash chain, and pure-Java algorithms (`WarehouseAlgorithms`, `WarehouseSimulation`, `AutoPilotEngine`).
- Use GitHub Actions to build all 4 platform downloads automatically.

### Approach 2 (Rejected): Gluon Mobile / GraalVM Native Image for JavaFX
- Compiling JavaFX 21 + Java 25 + MySQL JDBC through Gluon Substrate is fragile in CI, produces oversized binaries, lacks native Android Material ergonomics, and offers poor maintainability.

## 5. Architecture & Technical Decisions

### 5.1 Desktop Cross-Platform Readiness & Packaging (`pom.xml` + `src/main/java/`)
1. **Embedded Database Fallback (`Database.java` + `pom.xml`):**
   - Add `com.h2database:h2` to `pom.xml`.
   - **Database Connection & Fallback Resolution:**
     - If `DB_URL` is unset or equals the default `jdbc:mysql://localhost:3306/warehouse` (note: `run.sh` and `start-warehouse.sh` export this default), try connecting to localhost MySQL/MariaDB first using configured `DB_USER`/`DB_PASS`.
     - If localhost MySQL/MariaDB is unreachable (e.g., not installed or stopped on a fresh Windows/macOS/Linux download), transparently fall back to an embedded file-backed H2 database at `~/.warehouse-management/warehouse-db` (`jdbc:h2:file:...;MODE=MySQL;DATABASE_TO_LOWER=TRUE`), unless `DB_FORCE_MYSQL=true` or a non-default `DB_URL` is configured.
     - Note: On first H2 initialization (empty schema), execute a dedicated H2-compatible schema & demo seed (`src/main/resources/h2-init.sql` / Java initializer) containing the exact 3 warehouses, 4 suppliers, 15 products, 4 orders/items, and genesis-linked SHA-256 stock movements.
   - Ensure all existing JDBC queries in `*Model.java` (`ESCAPE '\\'`, `INSERT ...`, `PreparedStatement` parameters, `getGeneratedKeys()`, `SELECT ... FOR UPDATE`, timestamps) work cleanly on both MariaDB and H2 MySQL-mode, and expose `db.modeLabel()` (e.g., `"MariaDB/MySQL"` vs `"Embedded H2 (Offline)"`) for the status bar.
2. **Fat/Shaded Packaging & `jpackage` Support:**
   - Configure `maven-shade-plugin` (or `maven-dependency-plugin` to stage `target/app-libs` + main JAR) and note JavaFX platform modules: on each OS runner in GitHub Actions (`windows-latest`, `macos-latest`, `ubuntu-latest`), Maven resolves that runner's native JavaFX artifacts so `jpackage` packages the exact native JavaFX binaries for that OS into a self-contained runtime image (no separate Java installation required by end users).
   - Output artifacts per desktop OS:
     - **Windows (`windows-latest`):** `WarehouseManagement-Windows-x64.zip` (portable `jpackage` app-image) + `.exe` or `.msi` installer if WiX is available.
     - **macOS (`macos-latest`):** `WarehouseManagement-macOS.dmg` (or `.zip` fallback) with `.app` bundle.
     - **Linux (`ubuntu-latest`):** `WarehouseManagement-Linux-x64.deb` + `WarehouseManagement-Linux-x64.tar.gz`.

### 5.2 Standalone Native Android Application (`android/`)
1. **Project Structure & Toolchain:**
   - Gradle Android application in `android/` (`applicationId = "com.example.warehouse"`, `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, Java 17 source/target compatibility, Material 3 UI components).
   - Built with Gradle 8.x (`gradle/actions/setup-gradle@v4` in CI and standard `gradle/wrapper/gradle-wrapper.properties` + `gradlew` scripts).
2. **Local SQLite Database (`WarehouseDbHelper`):**
   - Implements the relational schema (`warehouses`, `suppliers`, `products`, `stock_movements`, `warehouse_orders`, `warehouse_order_items`) in Android SQLite with foreign keys enabled (`PRAGMA foreign_keys=ON`).
   - Seeds the exact same demo records on first creation (computing `making_date` / `expiry_date` relative to `LocalDate.now()` and computing genuine SHA-256 `prev_hash` / `entry_hash` chains).
   - Provides transactional operations matching desktop semantics:
     - Product CRUD + search + low-stock/expiry classification.
     - **Stock Movements & Order Fulfillment Parity (Builder/Design Call):** Android uses the exact same `MovementType` enum as desktop (`RECEIPT`, `DISPATCH`, `ADJUSTMENT`, `RETURN`, `EXPIRED_WRITEOFF`, `TRANSFER`) and identical SHA-256 payload formatting (`prevHash|sku|type|delta|before|after|ref|reason|operator`), full chain `verifyLedgerIntegrity()`, and identical order creation/fulfillment validation (`quantityAfter >= 0`, surfacing a clear warning badge if dispatching an expired item). This guarantees 100% parity with `StockMovementModel`, `OrderModel`, and `WarehouseSimulation.parseCopilotCommand`.
     - Supplier & Warehouse CRUD.
     - "Reset Demo Data" action to restore the clean demo state for presentations/grading.
3. **Domain Algorithms & Intelligence:**
   - Port/adapt the pure-Java domain models and engines (`WarehouseAlgorithms`, `WarehouseSimulation`, `AutoPilotEngine`, `CsvExporter` equivalents) for Java 17 in `android/app/src/main/java/com/example/warehouse/model/` so Android runs the exact same math:
     - ABC Pareto + EOQ + days-of-cover + expiry risk
     - 0/1 Knapsack DP restock planner
     - 2-opt warehouse floor pick-routing + savings %
     - Levenshtein fuzzy search
     - Monte Carlo demand & supply-crisis simulator (P10/P50/P90)
     - Z-score anomaly & fraud detector
     - Auto-Pilot (FEFO quarantine + EOQ auto-PO)
     - Copilot NLP parser (navigates tabs, searches SKUs, executes stock moves, runs DP restock / pick route / integrity check)
4. **Android UI & Navigation:**
   - Single-activity Material 3 shell (`MainActivity`) with Top App Bar (Title, Copilot shortcut button, Light/Dark theme toggle, Overflow menu with Export CSV & Reset Demo Data), Bottom Navigation bar for primary tabs, and Navigation Drawer (`NavigationView`) for all 9 sections:
     1. **Overview:** KPI summary cards (SKUs, Units, Retail Value in BDT/Tk, Low Stock, Expired), custom Canvas Stock Health & Capacity charts, quick actions.
     2. **Floor Twin:** Interactive touch Canvas map of warehouse Zones A–D and rack/bin cells colored by stock/expiry status; tap any bin for a detail BottomSheet with quick `+10 Restock`, `Write Off Expired`, and SKU info.
     - **Barcode/QR Scanner (Builder Call):** Manual SKU picker + quick-scan lookup matching desktop `HandheldScannerWindow`, PLUS an optional offline camera barcode/QR scan button via `zxing-android-embedded` (requires no Google Play Services, requests `CAMERA` permission only when tapped, and falls back smoothly to manual SKU entry on emulators or denied permission).
     3. **Inventory:** Search bar, filter chips (All / Low Stock / Expiring / Expired), SKU cards with status badges, FAB to add/edit SKU, quick stock movement dialog, and manual + camera Barcode/SKU lookup.
     4. **Orders:** Inbound & Outbound order cards, FAB to create order with line items, 1-tap Fulfill / Cancel buttons.
     5. **Stock Ledger:** Tamper-evident SHA-256 verification status banner, filter by movement type, chronological audit trail cards, FAB to record stock movement.
     6. **Smart Ops:** Sub-tabs for ABC/EOQ analysis, DP Restock Planner (budget input), 2-Opt Pick Route (for pending dispatch orders), and Auto-Pilot execution.
     7. **Forecast Lab:** SKU selector, surge % & supplier delay sliders, Run Monte Carlo simulation button, and custom Canvas P10/P50/P90 fan chart + stockout probability card.
     8. **Security & Sync (Builder Call — Remote Handheld Mode):** Z-score anomaly radar alerts list + optional LAN HTTP Scanner client (`POST /api/scan`, `GET /api/health`, `GET /api/analytics`) matching desktop `HandheldScannerWindow` (no two-way DB replication). Android enables `usesCleartextTraffic="true"` for local LAN IPs, and desktop `SecurityApiView` adds an optional "Allow LAN (0.0.0.0)" bind toggle (defaulting to `127.0.0.1` for local safety).
     9. **Suppliers & Warehouses:** Tabbed directory with Add/Edit/Delete support.
5. **Installable APK Signing:**
   - GitHub Actions generates or applies a release signing keystore (e.g., ephemeral release keystore created in CI or deterministic project debug/release keystore) and signs the output with `apksigner` / Gradle `signingConfig` so `WarehouseManagement-Android.apk` installs directly on any Android device without `INSTALL_PARSE_FAILED_NO_CERTIFICATES`.

### 5.3 GitHub Workflows & Documentation
- **`.gitignore`:** Ignore Maven `target/`, Gradle `.gradle/` & `build/`, IDE files, OS files, and runtime H2 DB files.
- **`.github/workflows/ci.yml`:** Runs on push/PR to `main` — verifies Java desktop tests (`mvn test`) and Android build + unit tests (`gradle testDebugUnitTest assembleDebug`).
- **`.github/workflows/release.yml`:** Runs on tag push (`v*`) and `workflow_dispatch` — builds Windows, macOS, Linux, and Android packages in parallel, uploads workflow artifacts, and creates/updates a GitHub Release with all 4 platform downloads attached.
- **`README.md`:** Documents features, direct GitHub Releases download instructions for all 4 platforms, local desktop run instructions, local Android build instructions, and MariaDB vs Embedded H2 configuration.

## 6. Left to the Builder

- Exact Gradle, AGP, and AndroidX/Material dependency versions compatible with `compileSdk = 35` and Java 17.
- Exact Material 3 XML layouts, dark/light color tokens aligned with `src/main/resources/styles.css`, and custom Canvas drawing code for the Floor Twin and Monte Carlo fan chart.
- Specific H2 compatibility adjustments for any MySQL-specific syntax in `ProductModel`, `OrderModel`, `StockMovementModel`, `SupplierModel`, and `WarehouseModel`.
- Unit tests covering H2 embedded fallback/schema initialization on desktop and algorithm/database integrity checks on Android.
