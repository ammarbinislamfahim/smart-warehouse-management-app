<div align="center">

<img src="src/main/resources/icon.png" width="96" alt="Warehouse Management logo">

# Warehouse Management System

**One warehouse. Three apps. One database.**

A stock control system written in Java that runs as a desktop application, an Android app
and a website — all signing in against the same central server, and all still usable when
the network drops.

[![Live demo](https://img.shields.io/badge/Live_demo-warehouse--central-2fbf7e?style=flat-square&logo=render&logoColor=white)](https://warehouse-central.onrender.com)
[![Release](https://img.shields.io/github/v/release/ammarbinislamfahim/smart-warehouse-management-app?style=flat-square&color=2fbf7e&label=release)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/ammarbinislamfahim/smart-warehouse-management-app/total?style=flat-square&color=2fbf7e)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest)
[![CI](https://img.shields.io/github/actions/workflow/status/ammarbinislamfahim/smart-warehouse-management-app/ci.yml?branch=main&style=flat-square&label=tests)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/actions/workflows/ci.yml)

[![Java](https://img.shields.io/badge/Java-25-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![JavaFX](https://img.shields.io/badge/JavaFX-21.0.5-1f8dd6?style=flat-square&logo=java&logoColor=white)](https://openjfx.io/)
[![Android](https://img.shields.io/badge/Android-API%2026--35-3DDC84?style=flat-square&logo=android&logoColor=white)](https://developer.android.com/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-Neon-336791?style=flat-square&logo=postgresql&logoColor=white)](https://neon.tech/)
[![Maven](https://img.shields.io/badge/Maven-3.9-C71A36?style=flat-square&logo=apachemaven&logoColor=white)](https://maven.apache.org/)
[![Tests](https://img.shields.io/badge/tests-61_passing-2fbf7e?style=flat-square)](#testing)

[**Download**](#-download) · [**Live site**](https://warehouse-central.onrender.com) · [**Screenshots**](#-screenshots) · [**Architecture**](#-architecture) · [**Build from source**](#-build-from-source)

</div>

---

## See it running

![Desktop application walkthrough](docs/media/demo.gif)

<div align="center"><sub><b>The desktop application:</b> inventory, the hash-chained stock ledger, the interactive 3D digital twin, and the ABC/EOQ planner. &nbsp;·&nbsp; <a href="docs/media/demo.mp4">▶ Full-quality MP4</a></sub></div>

---

##  What it does

|     | Feature | Detail |
| :-: | ------- | ------ |
| 📦 | **Inventory** | Full SKU create/edit/delete, search, category and expiry filters, CSV export, barcode lookup on the phone |
| 🧾 | **Orders** | Multi-line purchase orders and outbound dispatches, atomic stock updates, a warning before dispatching expired stock |
| 🔗 | **Tamper-evident ledger** | Every movement is SHA-256 hash-chained to the one before it, so editing a past row breaks the chain. One click verifies it |
| 🏗️ | **3D digital twin** | Orbit the racks, inspect any bin, simulate an AGV pick route. The phone gets a touch Floor Twin of zones A–D |
| 🧠 | **Smart ops** | ABC Pareto classification with EOQ order sizing, a 0/1 knapsack restock optimiser, and nearest-neighbour + 2-opt pick routing |
| 📈 | **Forecast lab** | Monte Carlo demand simulation (P10/P50/P90) with a supply-crisis stress test |
| 🛡️ | **Security radar** | Z-score detection of unusual dispatches, negative margins and expired stock still on sale |
| 📶 | **Works offline** | Every write on the phone is queued locally and replayed in order when the connection returns |
| 👥 | **Real accounts** | One `users` table for all three apps, PBKDF2 password hashing, ADMIN and STAFF roles |
| 🌗 | **Light and dark** | Both themes across the website and the desktop app |

---

##  Screenshots

### Website — the central server's own UI

|  |  |
| :-: | :-: |
| <img src="docs/media/web-dashboard.png" alt="Web dashboard"> | <img src="docs/media/web-inventory.png" alt="Web inventory"> |
| **Dashboard** — stock on hand, retail valuation, ledger integrity and what needs attention today | **Inventory** — every SKU with live expiry status and reorder levels |
| <img src="docs/media/web-ledger.png" alt="Web stock ledger"> | <img src="docs/media/web-users.png" alt="Web user administration"> |
| **Stock ledger** — the hash-chained audit trail, verifiable in one click | **Users** — administrators create accounts, reset passwords and disable devices |

<details>
<summary><b>More of the website</b> — orders, suppliers, warehouses, light mode, sign-in</summary>

<br>

|  |  |
| :-: | :-: |
| <img src="docs/media/web-orders.png" alt="Web orders"> | <img src="docs/media/web-warehouses.png" alt="Web warehouses"> |
| **Orders** — purchase and dispatch lines with fulfilment | **Warehouses** — sites, managers and capacity |
| <img src="docs/media/web-suppliers.png" alt="Web suppliers"> | <img src="docs/media/web-login.png" alt="Web sign-in"> |
| **Suppliers** — contacts and lead times | **Sign in** — nothing opens until somebody signs in |

**Light mode** is a cookie away, on every page:

|  |  |
| :-: | :-: |
| <img src="docs/media/web-dashboard-light.png" alt="Web dashboard in light mode"> | <img src="docs/media/web-inventory-light.png" alt="Web inventory in light mode"> |
| **Dashboard, light** | **Inventory, light** |

</details>

### Desktop — JavaFX

|  |  |
| :-: | :-: |
| <img src="docs/media/desktop-overview.png" alt="Desktop overview"> | <img src="docs/media/desktop-digital-twin.png" alt="Desktop 3D digital twin"> |
| **Overview** — valuation and cost charts, facility utilisation, priority queue | **Digital twin** — a live 3D replica of the floor with AGV pick simulation |
| <img src="docs/media/desktop-forecast-lab.png" alt="Desktop forecast lab"> | <img src="docs/media/desktop-smart-ops.png" alt="Desktop smart ops"> |
| **Forecast lab** — Monte Carlo trajectories and stockout risk ranking | **Smart ops** — ABC/EOQ analysis, knapsack restocking, 2-opt pick routes |

<details>
<summary><b>More of the desktop app</b> — inventory, ledger, orders, security, sign-in</summary>

<br>

|  |  |
| :-: | :-: |
| <img src="docs/media/desktop-inventory.png" alt="Desktop inventory"> | <img src="docs/media/desktop-stock-ledger.png" alt="Desktop stock ledger"> |
| **Inventory** — SKU inspector with bin location, expiry and pricing | **Stock ledger** — audit trail with per-entry hashes |
| <img src="docs/media/desktop-orders.png" alt="Desktop orders"> | <img src="docs/media/desktop-security-sync.png" alt="Desktop security and sync"> |
| **Orders** — build and fulfil multi-line orders | **Security & sync** — anomaly radar and the device pairing panel |

<div align="center"><img src="docs/media/desktop-login.png" alt="Desktop sign-in" width="360"><br><sub><b>Sign in</b> — the desktop app shows which database it reached before you type anything</sub></div>

</details>

### Android — Material 3

<div align="center">
<img src="docs/media/android-overview.png" width="200" alt="Android overview">
<img src="docs/media/android-floor-twin.png" width="200" alt="Android floor twin">
<img src="docs/media/android-inventory.png" width="200" alt="Android inventory">
<img src="docs/media/android-smart-ops.png" width="200" alt="Android smart ops">
</div>

<div align="center"><sub><b>Overview</b> (live sync status and an offline switch) &nbsp;·&nbsp; <b>Floor Twin</b> (tap a bin to restock or quarantine) &nbsp;·&nbsp; <b>Inventory</b> &nbsp;·&nbsp; <b>Smart Ops</b></sub></div>

---

##  Download

Installers for all four platforms are built by GitHub Actions from the tagged source.

| Platform | File | |
| -------- | ---- | - |
| 🤖 **Android** | `WarehouseManagement-Android.apk` | [![Download](https://img.shields.io/badge/download-apk-3DDC84?style=flat-square&logo=android&logoColor=white)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-Android.apk) |
| 🪟 **Windows** | `WarehouseManagement-Windows-x64.msi` · [portable zip](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-Windows-x64.zip) | [![Download](https://img.shields.io/badge/download-msi-0078D4?style=flat-square&logo=windows&logoColor=white)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-Windows-x64.msi) |
| 🍎 **macOS** | `WarehouseManagement-macOS.dmg` | [![Download](https://img.shields.io/badge/download-dmg-000000?style=flat-square&logo=apple&logoColor=white)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-macOS.dmg) |
| 🐧 **Linux** | `WarehouseManagement-Linux-x64.deb` · [tar.gz](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-Linux-x64.tar.gz) | [![Download](https://img.shields.io/badge/download-deb-E95420?style=flat-square&logo=linux&logoColor=white)](https://github.com/ammarbinislamfahim/smart-warehouse-management-app/releases/latest/download/WarehouseManagement-Linux-x64.deb) |

The desktop builds bundle their own Java runtime, so the machine you install them on
does not need a JDK. The APK is unsigned by Play standards — Android will ask you to
allow installation from an unknown source.

> **Accounts are not shipped with the apps.** The first administrator is created from
> environment variables on whichever server owns the database, and every other account is
> made from the website's Users page. Nothing is compiled into the binaries.

---

##  Architecture

```mermaid
flowchart TB
    subgraph clients [" "]
        direction LR
        DESKTOP["🖥️ Desktop<br/><sub>JavaFX · AppFx</sub>"]
        ANDROID["📱 Android<br/><sub>Material 3 · SQLite</sub>"]
        BROWSER["🌐 Browser<br/><sub>server-rendered HTML</sub>"]
    end

    SERVER["⚙️ <b>ServerMain</b><br/><sub>REST API + website in one Java process</sub>"]
    DB[("🗄️ PostgreSQL<br/><sub>Neon</sub>")]
    LOCAL[("💾 Local SQLite<br/><sub>+ outbox queue</sub>")]
    H2[("💾 Embedded H2<br/><sub>no-setup fallback</sub>")]

    BROWSER -->|"HTTPS forms"| SERVER
    ANDROID -->|"REST + X-Warehouse-Token"| SERVER
    ANDROID <-->|"writes first, always"| LOCAL
    DESKTOP -->|"JDBC when DB_URL is set"| DB
    DESKTOP -.->|"otherwise"| H2
    SERVER --> DB

    classDef client fill:#0f7a52,stroke:#2fbf7e,color:#fff
    classDef core fill:#1f2937,stroke:#2fbf7e,color:#fff
    classDef store fill:#334155,stroke:#64748b,color:#fff
    class DESKTOP,ANDROID,BROWSER client
    class SERVER core
    class DB,LOCAL,H2 store
```

One server owns the database. The website and the REST API are the same process, so a
change made in a browser is immediately visible on the phone, and the other way round.

**The desktop app and the website share their model, controller and database code.** The
Android app is a separate Gradle project, but its domain classes — `Product`, `Order`,
`StockMovement`, the hash-chained ledger, the optimisation algorithms — are deliberate
mirrors of the desktop ones, so both tiers agree on every calculation.

The website is written entirely in Java. `web/Html.java` builds the markup and holds the
stylesheet as a string constant; every action is an ordinary form POST followed by a
redirect. No template files, no front-end framework, nothing running in the browser.

### How the phone survives a dead network

```mermaid
sequenceDiagram
    participant U as Picker
    participant P as Phone (SQLite + outbox)
    participant S as Central server

    Note over P,S: 📵 No signal
    U->>P: Record a dispatch
    P->>P: Write to SQLite · append to outbox
    P-->>U: Saved (never fails on network)

    Note over P,S: 📶 Signal returns
    P->>S: Replay outbox, oldest first (each op carries an opId)
    S->>S: Skip any opId already in sync_applied_ops
    S-->>P: Applied
    P->>S: Only now, pull a fresh snapshot
    S-->>P: Current state
```

That ordering is the whole trick. Pulling a snapshot replaces the local tables, so
pulling while writes are still queued would silently discard changes the server has never
seen. The `opId` on every queued operation means a push that dies halfway can be retried
whole without counting the same stock movement twice.

Auto-Pilot is deliberately online-only: it plans across the entire warehouse and raises
purchase orders, so replaying it later could order stock twice.

---

## Security

This repository is public and the server it talks to is live, so the boundaries are worth
stating plainly.

| | |
| --- | --- |
| **Nothing opens without a sign-in** | Every data route checks the session first. Unauthenticated API calls get `401`; unauthenticated pages redirect to `/login` and return no content |
| **Passwords** | Salted PBKDF2-HMAC-SHA256. Never stored or transmitted in readable form, on any of the three tiers |
| **Sessions** | A token in `auth_sessions`, sent as `X-Warehouse-Token` or an `HttpOnly`, `SameSite=Lax`, HTTPS-only cookie. Disabling an account deletes its sessions, so a lost phone loses access at once |
| **Guess limiting** | Five failed sign-ins for the same account from the same address starts a 15-minute cooldown (`429`). Counting the address and the username together means nobody can lock an administrator out on purpose |
| **No credentials in this repo** | Database address, admin username and admin password are all environment variables set on the host. There are no seeded demo accounts — a fresh database contains exactly one administrator, created from `ADMIN_PASSWORD` on first start |
| **Attribution can't be faked** | The operator recorded against a movement or a fulfilled order is taken from the session, never from the request body |
| **The pairing key is not a password** | `WAREHOUSE_TOKEN` only lets a phone recognise a workstation during Wi-Fi discovery. It opens no data — that still needs a sign-in |

The `warehouse123` default in `AuthService` applies only to a database started with no
`ADMIN_PASSWORD` set. Set that variable before exposing a server to a network.

---

##  Build from source

### What you need

| For | Tooling |
| --- | ------- |
| Desktop + website | JDK 25, Maven 3.9+. JavaFX is downloaded by Maven — do not install it separately |
| Android | JDK 17, Android SDK platform 35. Gradle comes from the included `./gradlew` wrapper |
| Database | MariaDB/MySQL, **or PostgreSQL, or nothing at all** (embedded H2 is the automatic fallback) |

### Fastest possible start

```bash
git clone https://github.com/ammarbinislamfahim/smart-warehouse-management-app.git
cd smart-warehouse-management-app
mvn javafx:run
```

With no database installed and no `DB_URL` set, the app creates an embedded H2 database
under `~/.warehouse-management/`, builds the schema and seeds a realistic demo dataset —
15 products across 3 warehouses, suppliers, orders and a hash-chained movement history.

### With a real database

```bash
sudo mariadb < setup-demo.sql     # drops, recreates and seeds the `warehouse` database
./start-warehouse.sh              # checks tooling, starts MariaDB, launches the app
```

Demo dates are written relative to the load date, so reload `setup-demo.sql` shortly
before a demonstration if you want the expiry figures to look right.

### Website and central server

`ServerMain` runs the REST API and the website together with no JavaFX, so it works on a
machine with no display:

```bash
mvn -DskipTests package
mkdir -p /tmp/wh && cp target/warehouse-management-*.jar /tmp/wh/warehouse-server.jar
cp -r target/app-libs/libs /tmp/wh/libs && cd /tmp/wh
PORT=8085 ADMIN_PASSWORD=localadmin123 java -cp "warehouse-server.jar:libs/*" ServerMain
```

Then open <http://127.0.0.1:8085> and sign in as `admin`.

### Android

```bash
cd android
./gradlew assembleDebug          # APK at app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Android Studio writes `android/local.properties` with your SDK path the first time you
open the project.

### Configuration

| Variable | Meaning |
| -------- | ------- |
| `DB_URL` | `jdbc:postgresql://host/warehouse?sslmode=require`, a MySQL URL, or unset for H2 |
| `DB_USER`, `DB_PASS` | Database credentials |
| `ADMIN_USER`, `ADMIN_PASSWORD` | The first administrator, created once against an empty database |
| `WAREHOUSE_TOKEN` | Pairing key for Wi-Fi discovery only |
| `PORT` | Port for `ServerMain` |
| `DB_FORCE_MYSQL` | Set `true` to disable the H2 fallback and fail loudly instead |

An installed desktop app launched from a menu entry inherits no environment variables, so
`model/LocalSettings` also reads `DB_URL`, `DB_USER` and `DB_PASS` from
`~/.config/warehouse-management/env`. A real environment variable always wins over the file.

---

##  Testing

```bash
mvn test                              # 50 desktop, server and web tests
cd android && ./gradlew testDebugUnitTest   # 11 Android tests
```

Coverage includes the SHA-256 ledger chain and its tamper detection, the ABC/EOQ,
knapsack and 2-opt algorithms, Monte Carlo simulation, PBKDF2 hashing and role checks,
the offline outbox and its replay ordering, the H2 fallback, and the sign-in throttle.

---

##  Project layout

```
pom.xml                  Maven build for the desktop app and the server
schema.sql               Table definitions
setup-demo.sql           Demo database and sample data
start-warehouse.sh       Launcher: checks tooling, starts the database
Dockerfile, render.yaml  Hosting for the central server

src/main/java/
  AppFx.java             JavaFX entry point
  DesktopLauncher.java   Entry point used by jpackage builds
  ServerMain.java        Headless server: REST API plus website
  model/                 Domain, database access, algorithms, auth, HTTP server
  view/                  JavaFX screens
  controller/            Wiring between views and models
  web/                   The website: Html, WebPages, WebUi, FormData

android/app/src/main/java/com/example/warehouse/
  data/                  SQLite, outbox queue, server discovery, sync
  model/                 Mirrors of the desktop domain classes
  ui/                    One fragment or activity per screen
```

Full setup, packaging and hosting notes — including the `jpackage` recipe — are in
[`readme.txt`](readme.txt).

## License

[MIT](LICENSE). The libraries it uses keep their own licences.

---

<div align="center">
<sub>Built with Java 25, JavaFX and Android · Hosted on Render and Neon</sub>
</div>
