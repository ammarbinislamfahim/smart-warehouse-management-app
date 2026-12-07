# Warehouse Management System (Desktop + Standalone Android)

Cross-platform **Enterprise Warehouse Management System** available as native downloads for **Android**, **Windows**, **macOS**, and **Linux**.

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
