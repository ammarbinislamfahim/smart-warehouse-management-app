package model;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * Centralized JDBC connection configuration, automatic embedded H2 offline fallback,
 * transaction helper, and SQL utilities.
 */
public final class Database {
    private static final String DEFAULT_MYSQL_URL = "jdbc:mysql://localhost:3306/warehouse";
    private static final String LOOPBACK_MYSQL_URL = "jdbc:mysql://127.0.0.1:3306/warehouse";

    private final boolean autoFallback;
    private final boolean forceMysql;
    private final Path h2FallbackPath;

    private volatile String activeUrl;
    private volatile String activeUser;
    private volatile String activePass;
    private volatile boolean resolved;
    private volatile boolean usingH2;
    private volatile boolean usingPostgres;
    private volatile boolean h2Initialized;
    private volatile boolean postgresInitialized;

    @FunctionalInterface
    public interface SqlWork<T> {
        T execute(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface ConnectionProbe {
        boolean canConnect(String url, String user, String pass);
    }

    private final ConnectionProbe mysqlProbe;

    public Database() {
        this(
                env("DB_URL", DEFAULT_MYSQL_URL),
                env("DB_USER", "root"),
                env("DB_PASS", ""),
                true,
                "true".equalsIgnoreCase(env("DB_FORCE_MYSQL", "false")),
                defaultH2Path(),
                Database::tryConnectMysql
        );
    }

    public Database(String url, String user, String pass) {
        this(url, user, pass, false, false, defaultH2Path(), Database::tryConnectMysql);
    }

    private Database(
            String url,
            String user,
            String pass,
            boolean autoFallback,
            boolean forceMysql,
            Path h2FallbackPath,
            ConnectionProbe mysqlProbe
    ) {
        this.activeUrl = url;
        this.activeUser = user;
        this.activePass = pass;
        this.autoFallback = autoFallback;
        this.forceMysql = forceMysql;
        this.h2FallbackPath = h2FallbackPath;
        this.mysqlProbe = mysqlProbe;
        this.usingH2 = url != null && url.startsWith("jdbc:h2:");
        this.usingPostgres = url != null && url.startsWith("jdbc:postgresql:");
        this.resolved = !autoFallback;
    }

    public static Database forH2Path(Path dbFile) {
        return new Database(buildH2Url(dbFile), "sa", "", false, false, dbFile, Database::tryConnectMysql);
    }

    public static Database withAutoFallback(String url, String user, String pass, Path h2FallbackPath, boolean forceMysql) {
        return new Database(url, user, pass, true, forceMysql, h2FallbackPath, Database::tryConnectMysql);
    }

    static Database withAutoFallbackProbe(
            String url,
            String user,
            String pass,
            Path h2FallbackPath,
            boolean forceMysql,
            ConnectionProbe probe
    ) {
        return new Database(url, user, pass, true, forceMysql, h2FallbackPath, probe);
    }

    private static Path defaultH2Path() {
        return Path.of(System.getProperty("user.home", "."), ".warehouse-management", "warehouse-db");
    }

    private static String buildH2Url(Path dbFile) {
        String normalized = dbFile.toAbsolutePath().toString().replace('\\', '/');
        return "jdbc:h2:file:" + normalized + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=FALSE";
    }

    /**
     * Environment variable first, then the installed app's own settings file.
     * Started from a desktop menu there are no variables to inherit, so the
     * file is how an installed copy learns which database to use.
     */
    private static String env(String key, String fallback) {
        var value = System.getenv(key);
        if (value == null || value.isBlank()) {
            value = LocalSettings.get(key);
        }
        return (value != null && !value.isBlank()) ? value : fallback;
    }

    public String modeLabel() {
        ensureResolved();
        if (usingH2) {
            return "Embedded H2 (Offline)";
        }
        return usingPostgres ? "Cloud PostgreSQL" : "MariaDB/MySQL";
    }

    public boolean isEmbeddedH2() {
        ensureResolved();
        return usingH2;
    }

    /** True when pointed at the hosted central Postgres database. */
    public boolean isPostgres() {
        ensureResolved();
        return usingPostgres;
    }

    /**
     * SQL LIKE ESCAPE clause compatible with both MySQL (backslash-escaped literals)
     * and H2/Postgres (standard SQL literals).
     */
    public String likeEscape() {
        ensureResolved();
        return (usingH2 || usingPostgres) ? "ESCAPE '\\'" : "ESCAPE '\\\\'";
    }

    /**
     * Builds the "update the row if it already exists" tail of an INSERT.
     * MySQL/H2 and Postgres spell this differently, so the models ask for it
     * instead of hard-coding one vendor's syntax.
     */
    public String upsertSuffix(String keyColumn, String... updateColumns) {
        ensureResolved();
        var sb = new StringBuilder();
        if (usingPostgres) {
            sb.append("ON CONFLICT (").append(keyColumn).append(") DO UPDATE SET ");
            for (int i = 0; i < updateColumns.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(updateColumns[i]).append(" = EXCLUDED.").append(updateColumns[i]);
            }
        } else {
            sb.append("ON DUPLICATE KEY UPDATE ");
            for (int i = 0; i < updateColumns.length; i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                sb.append(updateColumns[i]).append(" = VALUES(").append(updateColumns[i]).append(')');
            }
        }
        return sb.toString();
    }

    private synchronized void ensureResolved() {
        if (resolved) {
            return;
        }
        resolved = true;
        if (!autoFallback) {
            return;
        }

        boolean isDefaultLocalhost = DEFAULT_MYSQL_URL.equals(activeUrl) || LOOPBACK_MYSQL_URL.equals(activeUrl);
        if (forceMysql || !isDefaultLocalhost) {
            return;
        }

        if (mysqlProbe.canConnect(activeUrl, activeUser, activePass)) {
            usingH2 = false;
            return;
        }

        // Fall back to embedded offline H2 database so packaged desktop downloads work out-of-the-box
        try {
            Path parent = h2FallbackPath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (Exception ignored) {
            // DriverManager will surface any unusable path error.
        }
        activeUrl = buildH2Url(h2FallbackPath);
        activeUser = "sa";
        activePass = "";
        usingH2 = true;
    }

    private static boolean tryConnectMysql(String url, String user, String pass) {
        try (var c = DriverManager.getConnection(url, user, pass)) {
            return c.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    public Connection connect() throws SQLException {
        ensureResolved();
        Connection conn = DriverManager.getConnection(activeUrl, activeUser, activePass);
        if (usingH2 && !h2Initialized) {
            synchronized (this) {
                if (!h2Initialized) {
                    SchemaSeeder.initializeIfEmpty(conn);
                    h2Initialized = true;
                }
            }
        }
        // A fresh hosted database starts empty, so build the schema on first use.
        if (usingPostgres && !postgresInitialized) {
            synchronized (this) {
                if (!postgresInitialized) {
                    SchemaSeeder.initializeIfEmpty(conn, true);
                    postgresInitialized = true;
                }
            }
        }
        return conn;
    }

    public boolean isConnected() {
        try (var c = connect()) {
            return c.isValid(2);
        } catch (SQLException e) {
            return false;
        }
    }

    /**
     * Runs work inside a single JDBC transaction with automatic rollback on failure.
     */
    public <T> T withTransaction(String errorMessage, SqlWork<T> work) {
        try (var c = connect()) {
            boolean originalAutoCommit = c.getAutoCommit();
            c.setAutoCommit(false);
            try {
                T result = work.execute(c);
                c.commit();
                return result;
            } catch (RuntimeException | SQLException ex) {
                try {
                    c.rollback();
                } catch (SQLException suppressed) {
                    ex.addSuppressed(suppressed);
                }
                if (ex instanceof IllegalArgumentException iae) {
                    throw iae;
                }
                throw new IllegalStateException(errorMessage, ex);
            } finally {
                try {
                    c.setAutoCommit(originalAutoCommit);
                } catch (SQLException ignored) {
                    // Connection is closing immediately via try-with-resources.
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException(errorMessage, e);
        }
    }

    /**
     * Escapes SQL LIKE special characters so user queries are treated literally.
     */
    public static String escapeLike(String query) {
        if (query == null) {
            return "";
        }
        return query
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    public static String likeContains(String query) {
        return "%" + escapeLike(query == null ? "" : query.trim().toLowerCase()) + "%";
    }
}
