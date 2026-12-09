===============================================================================
WAREHOUSE MANAGEMENT SYSTEM
Desktop (JavaFX) + Android + Website, sharing one central database
===============================================================================

CONTENTS

  1. What this project is
  2. What you need installed
  3. Database setup
  4. Building and running
  5. How the three versions share one database
  6. Accounts and sign-in
  7. Working offline and syncing later
  8. Main features
  9. Project layout
 10. Hosting the central server


-------------------------------------------------------------------------------
1. WHAT THIS PROJECT IS
-------------------------------------------------------------------------------

A warehouse stock control system written in Java, in three versions that all
work on the same data:

  Desktop    JavaFX application          entry point: AppFx / DesktopLauncher
  Android    Material 3 app, SQLite      entry point: ui.MainActivity
  Website    server-rendered HTML        entry point: ServerMain -> web.WebUi

The desktop app and the website share the same model, controller and database
code. The Android app is a separate Gradle project, but its domain classes
(Product, Order, StockMovement, the hash-chained ledger and the optimisation
algorithms) are deliberate mirrors of the desktop ones so the two agree on
every calculation.

The website is written entirely in Java. web/Html.java builds the HTML and
holds the stylesheet as a string constant, and every action is an ordinary
form POST followed by a redirect. There are no template files, no front-end
framework, and nothing runs in the browser.


-------------------------------------------------------------------------------
2. WHAT YOU NEED INSTALLED
-------------------------------------------------------------------------------

For the desktop app and the website:

  - JDK 25 (the pom.xml sets maven.compiler.release to 25)
  - Apache Maven 3.9 or newer
  - JavaFX is NOT a separate install. Maven downloads it (21.0.5).

For the Android app:

  - JDK 17
  - Android SDK with platform 35 installed
  - Gradle is NOT a separate install. Use the included ./gradlew wrapper.

For the database, any one of these:

  - MariaDB or MySQL on localhost:3306   (the normal choice for marking)
  - nothing at all                       (the app falls back to embedded H2)
  - PostgreSQL                           (used by the hosted central server)

Everything else is downloaded by Maven and Gradle on first build.


-------------------------------------------------------------------------------
3. DATABASE SETUP
-------------------------------------------------------------------------------

Two SQL files are included:

  schema.sql       creates every table (products, orders, order_items,
                   stock_movements, suppliers, warehouses, users,
                   auth_sessions, sync_applied_ops)

  setup-demo.sql   drops and recreates the `warehouse` database, then loads a
                   realistic demo dataset: 15 products across 3 warehouses,
                   suppliers, orders and a hash-chained movement history

To load the demo data into MariaDB or MySQL:

    sudo mariadb < setup-demo.sql

That is the quickest way to see the system with data in it. The demo dates are
written relative to the load date, so expiry and "expiring soon" figures only
look right if the file is loaded shortly before the demonstration.

IF YOU DO NOT WANT TO INSTALL A DATABASE AT ALL:

Run the application with no DB_URL set and no MariaDB running. It creates an
embedded H2 database at ~/.warehouse-management/warehouse-db, builds the
schema itself and seeds the demo data on first launch. Nothing else is needed.

The three database modes the code supports:

  1. Embedded H2  (automatic fallback, no setup, MySQL compatibility mode)
  2. MariaDB/MySQL on localhost:3306/warehouse, or wherever DB_URL points
  3. PostgreSQL   when DB_URL starts with jdbc:postgresql://

Set DB_FORCE_MYSQL=true to turn the H2 fallback off and fail loudly instead.
Database.upsertSuffix() emits the correct upsert syntax per dialect, so the
model classes contain no vendor-specific SQL.

Connection settings are read from the environment first (DB_URL, DB_USER,
DB_PASS). An installed copy of the desktop app, launched from a desktop menu,
inherits no environment variables, so model/LocalSettings also reads the same
three keys from ~/.config/warehouse-management/env if that file exists. A real
environment variable always wins over the file.


-------------------------------------------------------------------------------
4. BUILDING AND RUNNING
-------------------------------------------------------------------------------

4.1 DESKTOP APPLICATION

    mvn test            run the 48 unit and integration tests
    mvn javafx:run      compile and start the JavaFX desktop app

    Or use the launcher script, which also starts MariaDB if it is installed
    and can optionally reload the demo data:

        ./start-warehouse.sh
        ./start-warehouse.sh --setup      reload setup-demo.sql first
        ./start-warehouse.sh --console    text interface instead of JavaFX

4.2 WEBSITE AND CENTRAL SERVER

    ServerMain runs the REST API and the website together, with no JavaFX, so
    it works on a machine with no display:

        mvn -DskipTests package
        mkdir -p /tmp/wh
        cp target/warehouse-management-*.jar /tmp/wh/warehouse-server.jar
        cp -r target/app-libs/libs /tmp/wh/libs
        cd /tmp/wh
        PORT=8085 WAREHOUSE_TOKEN=LOCALTEST ADMIN_PASSWORD=localadmin123 \
          java -cp "warehouse-server.jar:libs/*" ServerMain

    Then open http://127.0.0.1:8085 and sign in as `admin` with the
    ADMIN_PASSWORD given above. With no DB_URL set this uses the local H2
    file, so it is safe to run against the demo data.

4.3 ANDROID APPLICATION

    Open the android/ folder in Android Studio, or build from the terminal:

        cd android
        ./gradlew testDebugUnitTest      run the Android unit tests
        ./gradlew assembleDebug          build the APK

    The APK is written to:

        android/app/build/outputs/apk/debug/app-debug.apk

    Install it on a connected phone with:

        adb install -r android/app/build/outputs/apk/debug/app-debug.apk

    Android Studio needs android/local.properties to contain the path to your
    Android SDK, for example:

        sdk.dir=/home/you/Android/Sdk

    That file is machine-specific and is not included; Android Studio writes
    it automatically the first time you open the project.

4.4 INSTALLING THE DESKTOP APP AS A REAL APPLICATION

    jpackage turns the built jar into a self-contained application with its
    own Java runtime, so the machine it is installed on needs no JDK:

        mvn -DskipTests package
        mkdir -p /tmp/wh/input
        cp target/warehouse-management-*.jar /tmp/wh/input/
        cp -r target/app-libs/libs /tmp/wh/input/libs

        jpackage --type app-image --name warehouse-management \
          --app-version 1.0.0 --input /tmp/wh/input \
          --main-jar warehouse-management-1.0-SNAPSHOT.jar \
          --main-class DesktopLauncher \
          --icon src/main/resources/icon.png --dest dist \
          --java-options "--enable-native-access=ALL-UNNAMED" \
          --java-options "--sun-misc-unsafe-memory-access=allow"

    Use --type deb instead of --type app-image to produce an installer.

    DesktopLauncher exists for exactly this purpose: JavaFX is on the
    classpath rather than the module path, and starting through that class
    skips the module check that would otherwise refuse to launch.

    Note for Debian and Ubuntu: the system JDK ships separate debug symbols
    that jlink copies into the result, which makes it about 886 MB. Deleting
    them brings it to 149 MB and changes nothing at run time:

        find dist -name "*.debuginfo" -delete


-------------------------------------------------------------------------------
5. HOW THE THREE VERSIONS SHARE ONE DATABASE
-------------------------------------------------------------------------------

One server owns the database. The website and the REST API are the same Java
process (ServerMain), so a change made on the website is immediately visible
to the phone, and vice versa.

The desktop app reaches the shared data by pointing DB_URL at the same
database. With no DB_URL it uses its own local database instead, which is
deliberate: the desktop app still works with no network.

The Android app finds a server by itself, trying in order:

  1. the server it used last time
  2. the hosted central server (data/SyncConfig.CLOUD_BASE_URL)
  3. a workstation on the same Wi-Fi, found by UDP broadcast on port 8099

A discovery probe must carry the shared pairing key (WAREHOUSE_TOKEN) before
a workstation will answer with its address. That key proves a probe came from
this app; it grants no access to any data. Nothing is paired by hand, and a
manual setup panel remains as a fallback if discovery is blocked.


-------------------------------------------------------------------------------
6. ACCOUNTS AND SIGN-IN
-------------------------------------------------------------------------------

All three versions sign in against one `users` table, so whichever server owns
the database decides who may use the system. Nothing opens until somebody
signs in, on any of the three.

  model/PasswordHash   Salted PBKDF2-HMAC-SHA256. Passwords are never stored
                       or transmitted in readable form. The Android app keeps
                       a matching copy of this class.

  model/AuthService    Checks a password, issues a session token into
                       auth_sessions, and manages accounts.

  POST /api/login      The only endpoint that accepts a password. It returns
                       the session token that every later request carries in
                       the X-Warehouse-Token header.

  /users               Administrator page on the website: create users, reset
                       passwords, promote to administrator, disable accounts.

There are two roles. ADMIN can do everything including user management. STAFF
can run every warehouse operation but cannot manage users.

Disabling an account deletes its sessions, so a lost phone loses access
immediately. Changing a password signs that person's other devices out.

model/LoginThrottle slows password guessing down. Five failed sign-ins for the
same account from the same address start a 15-minute cooldown, and the server
answers 429 until it passes. The address and the username are counted together
on purpose: a lock on the username alone would let anybody shut an
administrator out deliberately. A correct password clears the count at once.

The operator recorded against a stock movement or a fulfilled order is taken
from the session, never from the request body, so a phone cannot claim to be
somebody else by editing its JSON.

The first sign-in for an account has to reach a server. At that moment the
phone stores a salted hash of the password, so the same person can sign in
afterwards with no network at all and keep working.


-------------------------------------------------------------------------------
7. WORKING OFFLINE AND SYNCING LATER
-------------------------------------------------------------------------------

Every write on the phone is saved to local SQLite AND appended to an `outbox`
queue, so a missing network never fails a write.

When a connection returns, on launch or on demand, the queue is replayed to
the server oldest-first. Only once it has fully drained is a fresh snapshot
pulled down.

That ordering matters. Pulling a snapshot replaces the local tables, so
pulling while writes are still queued would silently discard changes the
server has never seen.

Each queued operation carries a client-generated opId. The server records the
ids it has applied in sync_applied_ops, so a phone that loses signal halfway
through a push can safely send the whole batch again without counting the
same stock movement twice.

Auto-Pilot is deliberately online-only. It plans across the whole warehouse
and raises purchase orders, so replaying it later could order stock twice.


-------------------------------------------------------------------------------
8. MAIN FEATURES
-------------------------------------------------------------------------------

Overview            Live figures for stock on hand, retail valuation in Tk,
                    low stock, expiring soon, expired and pending orders,
                    with stock health and warehouse capacity charts.

Inventory           Full SKU create/read/update/delete, search, expiry and
                    low-stock filters, CSV export, and barcode/QR lookup
                    using the camera on Android.

Orders              Multi-line purchase orders and outbound dispatches with
                    atomic stock updates and a warning before dispatching
                    expired stock.

Stock ledger        Every receipt, dispatch, adjustment, return, write-off
                    and transfer is hash-chained with SHA-256
                    (prev_hash -> entry_hash), so altering a past row breaks
                    the chain. One click verifies the whole chain.

Warehouse twin      Desktop: an interactive 3D JavaFX rack and bin explorer
                    with AGV route simulation.
                    Android: a touch Floor Twin canvas of zones A to D with
                    bin inspection sheets.

Smart ops           ABC Pareto classification with EOQ order sizing.
                    0/1 Knapsack dynamic programming restock optimiser.
                    Nearest-neighbour plus 2-opt pick-route optimiser.
                    500-trial Monte Carlo demand simulator (P10/P50/P90).
                    Auto-Pilot: FEFO expired quarantine and EOQ purchase
                    orders raised automatically.

Security radar      Statistical Z-score detection of unusual dispatches,
                    negative margins and expired stock still on sale, plus
                    ledger chain verification.


-------------------------------------------------------------------------------
9. PROJECT LAYOUT
-------------------------------------------------------------------------------

  pom.xml                      Maven build for the desktop app and server
  schema.sql                   Table definitions
  setup-demo.sql               Demo database and sample data
  run.sh                       Quick console run
  start-warehouse.sh           Launcher: checks tools, starts the database
  Dockerfile, render.yaml      Used to host the central server

  src/main/java/
    AppFx.java                 JavaFX application entry point
    DesktopLauncher.java       Entry point used by jpackage builds
    ServerMain.java            Headless server: REST API plus website
    project.java               Console interface
    model/                     Domain classes, database access, algorithms,
                               authentication, the HTTP server
    view/                      JavaFX screens
    controller/                Wiring between the views and the models
    web/                       The website: Html, WebPages, WebUi, FormData

  src/test/java/               48 JUnit tests

  android/
    gradlew, gradlew.bat       Gradle wrapper, so no Gradle install is needed
    app/build.gradle           Android build configuration
    app/src/main/java/com/example/warehouse/
      data/                    SQLite, outbox queue, server discovery, sync
      model/                   Mirrors of the desktop domain classes
      ui/                      Fragments and activities, one per screen
    app/src/main/res/          Layouts, drawables, themes
    app/src/test/java/         Android unit tests


-------------------------------------------------------------------------------
10. HOSTING THE CENTRAL SERVER
-------------------------------------------------------------------------------

The central server is ServerMain in a Docker container. It is hosted on Render
with a PostgreSQL database on Neon, both on their free plans.

Environment variables the server reads:

  DB_URL            jdbc:postgresql://host/warehouse?sslmode=require
  DB_USER           database user
  DB_PASS           database password
  WAREHOUSE_TOKEN   pairing key used only by Wi-Fi discovery
  ADMIN_USER        username of the first administrator
  ADMIN_PASSWORD    password for that administrator
  PORT              port to listen on, supplied by the host

The administrator account is created once, on the first start against an empty
database. Everybody else is created from the website's Users page, so no
password is ever compiled into the desktop app or the APK.

No credentials are stored in this project. The values above are set on the
hosting platform, and the database address for an installed desktop app lives
in ~/.config/warehouse-management/env outside the project folder.

To point the Android app at a different server, change CLOUD_BASE_URL in
android/app/src/main/java/com/example/warehouse/data/SyncConfig.java and
rebuild the APK. It is an address, not a secret: nobody gets any data from it
without signing in.

A free Render service sleeps after 15 minutes without traffic and takes about
40 seconds to wake. .github/workflows/keepalive.yml pings it every 10 minutes
to avoid that pause during a demonstration.

===============================================================================
