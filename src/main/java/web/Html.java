package web;

import java.util.ArrayList;
import java.util.List;

import model.UserAccount;

/**
 * Builds the HTML and CSS the browser receives. Everything here is plain Java
 * string work, so the whole web tier stays inside .java files with no template
 * engine and no JavaScript.
 */
public final class Html {

    private Html() {
    }

    /** Escapes text so a product name containing &lt; or &amp; cannot break the page. */
    public static String esc(String raw) {
        if (raw == null) {
            return "";
        }
        var sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&#39;");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    public record NavItem(String path, String label) {
    }

    private static final List<NavItem> NAV = List.of(
            new NavItem("/", "Dashboard"),
            new NavItem("/inventory", "Inventory"),
            new NavItem("/orders", "Orders"),
            new NavItem("/movements", "Ledger"),
            new NavItem("/suppliers", "Suppliers"),
            new NavItem("/warehouses", "Warehouses")
    );

    /** The Users section only appears for administrators. */
    private static List<NavItem> navFor(UserAccount user) {
        if (user == null || !user.isAdmin()) {
            return NAV;
        }
        var items = new ArrayList<>(NAV);
        items.add(new NavItem("/users", "Users"));
        return items;
    }

    public static String page(String title, String activePath, String modeLabel,
                              UserAccount user, String notice, String error, String body) {
        var nav = new StringBuilder();
        for (NavItem item : navFor(user)) {
            boolean active = item.path().equals(activePath);
            nav.append("<a class=\"navlink").append(active ? " active" : "").append("\" href=\"")
                    .append(esc(item.path())).append("\">").append(esc(item.label())).append("</a>");
        }

        var banner = new StringBuilder();
        if (notice != null && !notice.isBlank()) {
            banner.append("<p class=\"flash ok\">").append(esc(notice)).append("</p>");
        }
        if (error != null && !error.isBlank()) {
            banner.append("<p class=\"flash bad\">").append(esc(error)).append("</p>");
        }

        String who = user == null
                ? ""
                : "<span class=\"mode\">" + esc(user.displayName())
                        + " · " + esc(user.role().name()) + "</span>";

        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s · Warehouse</title>
                <link rel="stylesheet" href="/app.css">
                </head>
                <body>
                <header class="topbar">
                  <span class="brand">Warehouse Control</span>
                  <nav>%s</nav>
                  <span class="spacer"></span>
                  <span class="mode">%s</span>
                  %s
                  <a class="navlink" href="/logout">Sign out</a>
                </header>
                <main class="wrap">
                <h1>%s</h1>
                %s
                %s
                </main>
                </body>
                </html>
                """.formatted(esc(title), nav, esc(modeLabel), who, esc(title), banner, body);
    }

    public static String loginPage(String error, String notice) {
        var banner = new StringBuilder();
        if (notice != null && !notice.isBlank()) {
            banner.append("<p class=\"flash ok\">").append(esc(notice)).append("</p>");
        }
        if (error != null && !error.isBlank()) {
            banner.append("<p class=\"flash bad\">").append(esc(error)).append("</p>");
        }
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Sign in · Warehouse</title>
                <link rel="stylesheet" href="/app.css">
                </head>
                <body class="centered">
                <form class="card login" method="post" action="/login">
                  <h1>Warehouse Control</h1>
                  <p class="muted">Sign in with your warehouse account</p>
                  %s
                  <label>Username
                    <input name="username" autocomplete="username" autofocus required>
                  </label>
                  <label>Password
                    <input type="password" name="password" autocomplete="current-password" required>
                  </label>
                  <button class="primary" type="submit">Sign in</button>
                </form>
                </body>
                </html>
                """.formatted(banner);
    }

    /** Coloured status pill. Keeps tables scannable from across a room. */
    public static String badge(String text) {
        String kind = switch (text == null ? "" : text.toUpperCase()) {
            case "EXPIRED", "OUT OF STOCK", "CANCELLED", "DISABLED" -> "bad";
            case "LOW STOCK", "EXPIRING SOON", "PENDING" -> "warn";
            default -> "good";
        };
        return "<span class=\"badge " + kind + "\">" + esc(text) + "</span>";
    }

    public static String card(String label, String value, String sub) {
        return "<div class=\"card metric\"><span class=\"label\">" + esc(label)
                + "</span><strong>" + esc(value) + "</strong><span class=\"muted\">"
                + esc(sub) + "</span></div>";
    }

    public static String textField(String label, String name, String value, boolean required) {
        return "<label>" + esc(label) + "<input name=\"" + esc(name) + "\" value=\""
                + esc(value) + "\"" + (required ? " required" : "") + "></label>";
    }

    public static String numberField(String label, String name, String value, String step) {
        return "<label>" + esc(label) + "<input type=\"number\" step=\"" + esc(step)
                + "\" name=\"" + esc(name) + "\" value=\"" + esc(value) + "\"></label>";
    }

    public static String dateField(String label, String name, String value) {
        return "<label>" + esc(label) + "<input type=\"date\" name=\"" + esc(name)
                + "\" value=\"" + esc(value) + "\" required></label>";
    }

    /** Dropdown built from id/label pairs, with one option preselected. */
    public static String select(String label, String name, List<String[]> options,
                                String selected, boolean allowBlank) {
        var sb = new StringBuilder("<label>").append(esc(label))
                .append("<select name=\"").append(esc(name)).append("\">");
        if (allowBlank) {
            sb.append("<option value=\"\">— none —</option>");
        }
        for (String[] opt : options) {
            boolean isSel = opt[0].equals(selected);
            sb.append("<option value=\"").append(esc(opt[0])).append('"')
                    .append(isSel ? " selected" : "").append('>')
                    .append(esc(opt[1])).append("</option>");
        }
        return sb.append("</select></label>").toString();
    }

    public static final String CSS = """
            :root {
              --bg: #0f1420; --panel: #19202e; --line: #2a3346; --ink: #e8edf7;
              --muted: #93a0b8; --accent: #4f8cff; --good: #35c08a; --warn: #e5a53f; --bad: #e5604f;
            }
            * { box-sizing: border-box; }
            body {
              margin: 0; background: var(--bg); color: var(--ink);
              font: 15px/1.5 system-ui, -apple-system, Segoe UI, Roboto, sans-serif;
            }
            body.centered { display: grid; place-items: center; min-height: 100vh; }
            .topbar {
              display: flex; align-items: center; gap: 18px; flex-wrap: wrap;
              padding: 12px 22px; background: var(--panel); border-bottom: 1px solid var(--line);
            }
            .brand { font-weight: 700; letter-spacing: .2px; }
            .topbar nav { display: flex; gap: 4px; flex-wrap: wrap; }
            .spacer { flex: 1; }
            .mode { color: var(--muted); font-size: 13px; }
            .navlink {
              color: var(--muted); text-decoration: none; padding: 6px 11px; border-radius: 7px;
            }
            .navlink:hover { background: #222c3e; color: var(--ink); }
            .navlink.active { background: var(--accent); color: #fff; }
            .wrap { max-width: 1180px; margin: 0 auto; padding: 24px 22px 60px; }
            h1 { font-size: 23px; margin: 6px 0 18px; }
            h2 { font-size: 17px; margin: 28px 0 12px; }
            .muted { color: var(--muted); font-size: 13px; }
            .cards { display: flex; flex-wrap: wrap; gap: 14px; }
            .card {
              background: var(--panel); border: 1px solid var(--line);
              border-radius: 11px; padding: 15px 17px;
            }
            .metric { min-width: 165px; display: flex; flex-direction: column; gap: 3px; }
            .metric .label { color: var(--muted); font-size: 12px; text-transform: uppercase; }
            .metric strong { font-size: 24px; }
            table { width: 100%; border-collapse: collapse; margin-top: 10px; font-size: 14px; }
            th, td { text-align: left; padding: 9px 11px; border-bottom: 1px solid var(--line); }
            th { color: var(--muted); font-weight: 600; font-size: 12px; text-transform: uppercase; }
            tr:hover td { background: #1d2534; }
            .badge { padding: 2px 9px; border-radius: 999px; font-size: 12px; font-weight: 600; }
            .badge.good { background: rgba(53,192,138,.16); color: var(--good); }
            .badge.warn { background: rgba(229,165,63,.16); color: var(--warn); }
            .badge.bad  { background: rgba(229,96,79,.16);  color: var(--bad); }
            form.grid {
              display: grid; grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
              gap: 13px; align-items: end;
            }
            label { display: flex; flex-direction: column; gap: 5px; font-size: 13px; color: var(--muted); }
            input, select, textarea {
              background: #121827; border: 1px solid var(--line); color: var(--ink);
              border-radius: 7px; padding: 8px 10px; font: inherit; width: 100%;
            }
            input:focus, select:focus { outline: 2px solid var(--accent); border-color: transparent; }
            button {
              border: 0; border-radius: 7px; padding: 9px 15px; font: inherit;
              font-weight: 600; cursor: pointer; background: #2b3346; color: var(--ink);
            }
            button.primary { background: var(--accent); color: #fff; }
            button.ghost { background: transparent; border: 1px solid var(--line); color: var(--muted); }
            button.danger { background: rgba(229,96,79,.16); color: var(--bad); }
            .inline { display: inline; }
            .toolbar { display: flex; gap: 9px; flex-wrap: wrap; align-items: center; margin-bottom: 6px; }
            .toolbar form { display: flex; gap: 9px; }
            .flash { padding: 10px 14px; border-radius: 8px; font-size: 14px; }
            .flash.ok  { background: rgba(53,192,138,.14); color: var(--good); }
            .flash.bad { background: rgba(229,96,79,.14);  color: var(--bad); }
            .login { width: min(360px, 92vw); display: flex; flex-direction: column; gap: 13px; }
            .login h1 { margin: 0; }
            .hash { font-family: ui-monospace, Menlo, Consolas, monospace; font-size: 12px; color: var(--muted); }
            """;
}
