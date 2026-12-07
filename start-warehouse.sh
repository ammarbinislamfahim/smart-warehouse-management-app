#!/usr/bin/env bash
# Launcher. Options: --console, --setup

cd "$(dirname "$(readlink -f "$0")")" || exit 1

# Preserve user-provided DB_* variables if set
export DB_USER="${DB_USER:-root}"
export DB_PASS="${DB_PASS:-}"
export DB_URL="${DB_URL:-jdbc:mysql://localhost:3306/warehouse}"

MODE="desktop"
RELOAD_DATA="no"
for arg in "$@"; do
  case "$arg" in
    --console) MODE="console" ;;
    --setup)   RELOAD_DATA="yes" ;;
    --help|-h)
      echo "Usage: ./start-warehouse.sh [--console] [--setup]"
      exit 0 ;;
    *) echo "Unknown option: $arg"; exit 1 ;;
  esac
done

say()  { printf '%s\n' "$*"; }
step() { printf '\n  >> %s\n' "$*"; }

# pause so the message stays visible on a double-click launch
fail() {
  printf '\n  !! %s\n\n' "$*"
  read -r -p "  Press Enter to close this window... " _
  exit 1
}

say "============================================"
say "   Warehouse Management System"
say "============================================"

# ---------- 1. Tools ----------
step "Checking Java and Maven"
command -v java >/dev/null 2>&1 || fail "Java is not installed. Install it with: sudo apt install default-jdk"
command -v mvn  >/dev/null 2>&1 || fail "Maven is not installed. Install it with: sudo apt install maven"
say "     $(java -version 2>&1 | head -1)"

# ---------- 2. Database ----------
step "Checking the database"
if systemctl is-active --quiet mariadb || systemctl is-active --quiet mysql; then
  say "     Already running."
else
  say "     Not running. Starting it now - type your password if asked."
  sudo systemctl start mariadb
  sleep 3
  systemctl is-active --quiet mariadb || systemctl is-active --quiet mysql \
    || fail "The database would not start. Try it by hand: sudo systemctl start mariadb"
  say "     Started."
fi

# ---------- 3. Optional data reload ----------
if [ "$RELOAD_DATA" = "yes" ]; then
  step "Reloading the demo data - type your password if asked"
  sudo mariadb < setup-demo.sql || fail "Could not load setup-demo.sql"
  say "     Demo data reloaded."
fi

# ---------- 4. Build ----------
step "Building the project"
mvn -q compile || fail "The build failed. Read the errors above, or try: mvn clean compile"
say "     Build successful."

# ---------- 5. Run ----------
if [ "$MODE" = "console" ]; then
  step "Starting the console interface"
  say ""
  [ -f target/cp.txt ] || mvn -q dependency:build-classpath -Dmdep.outputFile=target/cp.txt
  java -cp "target/classes:$(cat target/cp.txt)" project
else
  step "Starting the desktop interface"
  say "     The application window is opening. Close it to come back here."
  say ""
  # Maven puts JavaFX on the module path for us
  mvn -q javafx:run || fail "The application stopped unexpectedly. Read the errors above."
fi

say ""
say "  Application closed."
