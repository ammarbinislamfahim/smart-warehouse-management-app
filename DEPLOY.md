# Hosting the central server

The central server is `ServerMain`. It runs the same REST API the desktop and
phone already use, plus the website, with no JavaFX. All three versions then
read and write one shared database.

Two free accounts are needed: **Neon** for the database and **Render** for the
server.

## Already running

This project is deployed. The steps below are the recipe for doing it again.

| What | Where |
|------|-------|
| Website and REST API | <https://warehouse-central.onrender.com> |
| Health check | <https://warehouse-central.onrender.com/healthz> |
| Database | Neon project `warehouse-central`, database `warehouse`, Singapore |

The six secrets live in the Render dashboard, not in this repository. Sign in
on the website with the `ADMIN_USER` account, then add everyone else from the
**Users** page.

---

## 1. Create the database (Neon)

A free Render service has no persistent disk — its filesystem is wiped on every
restart. So the data has to live somewhere else, or it disappears every time the
server sleeps.

1. Sign up at <https://neon.com> and create a project.
2. Create a database called `warehouse`.
3. Copy the connection string. It looks like:

   ```
   postgresql://myuser:mypassword@ep-cool-rain-12345.ap-southeast-1.aws.neon.tech/warehouse?sslmode=require
   ```

4. Split it into the three values the app wants. **JDBC needs its own prefix and
   no username or password inside the URL:**

   | Variable  | Value |
   |-----------|-------|
   | `DB_URL`  | `jdbc:postgresql://ep-cool-rain-12345.ap-southeast-1.aws.neon.tech/warehouse?sslmode=require` |
   | `DB_USER` | `myuser` |
   | `DB_PASS` | `mypassword` |

You do not need to create any tables. The server builds the schema and seeds the
demo data the first time it connects.

---

## 2. Deploy the server (Render)

1. Push this repository to GitHub.
2. At <https://render.com>, choose **New → Web Service** and pick the repo.
3. Render detects the `Dockerfile`. Choose the **Free** plan.
4. Add these environment variables:

   | Variable | Value |
   |----------|-------|
   | `DB_URL` | from step 1 |
   | `DB_USER` | from step 1 |
   | `DB_PASS` | from step 1 |
   | `WAREHOUSE_TOKEN` | a key you invent, e.g. `WH7K9M2P4X` — used only by Wi-Fi discovery |
   | `ADMIN_USER` | the first administrator's username, e.g. `admin` |
   | `ADMIN_PASSWORD` | that administrator's password — pick a real one |

   `WAREHOUSE_TOKEN` must stay the same from now on, so phones keep finding the
   server across restarts. It is not a data credential: every request needs a
   session earned by signing in.

   The administrator account is created once, on the first start against an
   empty database. Everybody else is created from the website's **Users** page,
   so no password is ever compiled into the desktop app or the APK.

5. Deploy, then check it:

   ```
   https://your-service.onrender.com/healthz     -> {"status":"ok","database":true,...}
   https://your-service.onrender.com/            -> the website sign-in page
   ```

   The first request after a sleep takes about 40 seconds. That is normal on the
   free plan.

---

## 3. Stop it falling asleep

Free Render services sleep after 15 minutes with no traffic. The ping has to
come from **outside** — when the container is suspended, any timer inside the
app is suspended too, so it cannot wake itself.

**In this repo:** `.github/workflows/keepalive.yml` already pings every 10
minutes. Add one repository secret to switch it on:

* GitHub repo → Settings → Secrets and variables → Actions → New secret
* Name `SERVER_URL`, value `https://your-service.onrender.com` (no trailing slash)

**Backup, worth doing before a demo:** GitHub's scheduled runs are best-effort
and can be 5–15 minutes late. Add a second pinger at <https://cron-job.org>
(free) hitting the same `/healthz` every 10 minutes. Two pingers cost nothing
and mean a late run can't give you a cold start mid-presentation.

### Two limits to know about

* **750 free instance-hours per month, per account.** A full month running
  non-stop is about 744 hours, so one always-awake service just fits — but you
  cannot run a second free service beside it without going over and getting
  suspended until the month resets.
* **Neon also auto-suspends when idle**, but it wakes in under a second, so it
  does not matter. The `/healthz` ping touches the database, which keeps it warm
  anyway.

Keeping a free instance awake like this is tolerated rather than officially
blessed. Fine for a student project; not something Render promises to allow
forever.

---

## 4. Point the phone at it

Edit `android/app/src/main/java/com/example/warehouse/data/SyncConfig.java`:

```java
public static final String CLOUD_BASE_URL = "https://your-service.onrender.com";
```

That is the only thing to set, and it is an address, not a secret. Rebuild the
APK. The app now finds a server on its own, in this order:

1. the server it used last time
2. the cloud server above, whenever there is internet
3. a workstation on the same Wi-Fi, found by UDP broadcast

If all three fail it keeps working offline and uploads everything once a
connection returns. Nothing is paired by hand anywhere in that path — the manual
setup panel is still there as a fallback if discovery is blocked.

Finding a server is not the same as getting in. The user signs in with their own
username and password, the server hands back a session token, and that token is
what every later request carries. Nothing secret is built into the APK, and an
administrator can cut off a lost phone by disabling the account on the website.

The first sign-in for an account needs a connection. After that the phone keeps
a salted hash of the password, so the same person can sign in and keep working
with no network at all; the queue uploads when a server is back.

---

## 5. Point the desktop at it (optional)

To make the desktop share the same central data **and the same user accounts**
instead of its own local database, start it with the same three variables:

```bash
DB_URL="jdbc:postgresql://ep-...neon.tech/warehouse?sslmode=require" \
DB_USER="myuser" \
DB_PASS="mypassword" \
./start-warehouse.sh
```

An app started from the desktop menu inherits no variables, so an **installed**
copy reads the same three keys from a settings file instead:

```
~/.config/warehouse-management/env

DB_URL=jdbc:postgresql://ep-...neon.tech/warehouse?sslmode=require
DB_USER=myuser
DB_PASS=mypassword
```

A real environment variable always wins over the file, and the file lives
outside the project so no password is ever committed. Give it `chmod 600`.

With neither set it behaves exactly as before: MariaDB if running, else a
local H2 file. That fallback is deliberate — the desktop still works with no
internet.

---

## 6. Install the desktop app on a machine

`jpackage` turns the built jar into a self-contained app with its own Java
runtime, so the machine it is installed on needs no JDK and no Maven:

```bash
mvn -DskipTests package
mkdir -p /tmp/wh/input && cp target/warehouse-management-*.jar /tmp/wh/input/
cp -r target/app-libs/libs /tmp/wh/input/libs

jpackage --type app-image --name warehouse-management --app-version 1.0.0 \
  --input /tmp/wh/input --main-jar warehouse-management-1.0-SNAPSHOT.jar \
  --main-class DesktopLauncher --icon src/main/resources/icon.png \
  --dest target/dist \
  --java-options "--enable-native-access=ALL-UNNAMED" \
  --java-options "--sun-misc-unsafe-memory-access=allow"

# Debian's JDK ships separate debug symbols that jlink copies in; they are
# about 700 MB of the result and are not needed to run anything.
find target/dist -name "*.debuginfo" -delete
```

`DesktopLauncher` exists for exactly this: JavaFX is on the classpath rather
than the module path, and launching through it skips the module check that
would otherwise refuse to start.

Swap `--type app-image` for `--type deb` to get an installer instead
(`sudo dpkg -i target/dist/warehouse-management_1.0.0_amd64.deb`, installs to
`/opt/warehouse-management`). Either way the app reads the settings file above,
so it opens on the same central data as the phone and the website.

---

## Local check without Docker

The daemon is not needed to confirm the server runs the way the image does:

```bash
mvn -DskipTests package
mkdir -p /tmp/wh && cp target/warehouse-management-*.jar /tmp/wh/warehouse-server.jar
cp -r target/app-libs/libs /tmp/wh/libs
cd /tmp/wh && PORT=8085 WAREHOUSE_TOKEN=LOCALTEST ADMIN_PASSWORD=localadmin123 \
  java -cp "warehouse-server.jar:libs/*" ServerMain
```

Then open <http://127.0.0.1:8085>. With no `DB_URL` it uses the local H2 file, so
this is safe to run against demo data.

To build the image itself once the Docker daemon is running:

```bash
docker build -t warehouse-central .
docker run --rm -p 8085:8085 -e PORT=8085 \
  -e WAREHOUSE_TOKEN=LOCALTEST -e ADMIN_PASSWORD=localadmin123 warehouse-central
```
