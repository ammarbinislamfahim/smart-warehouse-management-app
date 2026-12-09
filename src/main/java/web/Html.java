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

    // ---------- Appearance ----------

    /** The two looks the site ships with. A cookie remembers which one you chose. */
    public static final String DARK = "dark";
    public static final String LIGHT = "light";

    /** Anything unrecognised falls back to the dark look the site started with. */
    public static String theme(String raw) {
        return LIGHT.equals(raw) ? LIGHT : DARK;
    }

    /**
     * The control that flips the look and returns to the page you were on. It is
     * a form rather than a link so that opening an address cannot change the
     * setting, and it needs no JavaScript.
     */
    private static String themeToggle(String theme, String returnPath, boolean fullWidth) {
        boolean dark = DARK.equals(theme);
        String glyph = dark
                ? "<circle cx='12' cy='12' r='4'/><path d='M12 2v2M12 20v2M4.9 4.9l1.4 1.4"
                        + "M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4'/>"
                : "<path d='M12 3a6 6 0 0 0 9 9 9 9 0 1 1-9-9Z'/>";
        return "<form class=\"themeform\" method=\"post\" action=\"/theme\">"
                + "<input type=\"hidden\" name=\"to\" value=\"" + (dark ? LIGHT : DARK) + "\">"
                + "<input type=\"hidden\" name=\"next\" value=\"" + esc(returnPath) + "\">"
                + "<button class=\"ghost" + (fullWidth ? " wide" : "") + "\" type=\"submit\">"
                + icon(glyph) + (dark ? "Light mode" : "Dark mode") + "</button></form>";
    }

    // ---------- Navigation ----------

    /** A line icon, drawn in the colour of whatever text it sits beside. */
    private static String icon(String paths) {
        return "<svg class=\"ico\" viewBox=\"0 0 24 24\" fill=\"none\" stroke=\"currentColor\""
                + " stroke-width=\"1.5\" stroke-linecap=\"round\" stroke-linejoin=\"round\""
                + " aria-hidden=\"true\">" + paths + "</svg>";
    }

    public record NavItem(String path, String label, String group, String glyph) {
    }

    private static final String OPS = "Operations";
    private static final String DIRECTORY = "Directory";
    private static final String ADMIN = "Administration";

    private static final List<NavItem> NAV = List.of(
            new NavItem("/", "Dashboard", OPS,
                    "<rect x='3' y='3' width='7' height='9' rx='1'/><rect x='14' y='3' width='7' height='5' rx='1'/>"
                            + "<rect x='14' y='12' width='7' height='9' rx='1'/><rect x='3' y='16' width='7' height='5' rx='1'/>"),
            new NavItem("/inventory", "Inventory", OPS,
                    "<path d='M21 16V8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4"
                            + "a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z'/><path d='m3.3 7 8.7 5 8.7-5'/><path d='M12 22V12'/>"),
            new NavItem("/orders", "Orders", OPS,
                    "<rect width='8' height='4' x='8' y='2' rx='1'/><path d='M16 4h2a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H6"
                            + "a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2h2'/><path d='M12 11h4'/><path d='M12 16h4'/>"),
            new NavItem("/movements", "Stock ledger", OPS,
                    "<path d='M3 12a9 9 0 1 0 3-6.7L3 8'/><path d='M3 3v5h5'/><path d='M12 7v5l4 2'/>"),
            new NavItem("/suppliers", "Suppliers", DIRECTORY,
                    "<path d='M14 18V6a1 1 0 0 0-1-1H3a1 1 0 0 0-1 1v11a1 1 0 0 0 1 1h2'/>"
                            + "<path d='M14 9h4l4 4v4a1 1 0 0 1-1 1h-2'/><circle cx='7.5' cy='18.5' r='2.5'/>"
                            + "<circle cx='17.5' cy='18.5' r='2.5'/>"),
            new NavItem("/warehouses", "Warehouses", DIRECTORY,
                    "<path d='M22 9.4V20a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V9.4a2 2 0 0 1 1.26-1.85l8-3.2a2 2 0 0 1 1.48 0"
                            + "l8 3.2A2 2 0 0 1 22 9.4Z'/><path d='M7 22v-7h10v7'/><path d='M7 18h10'/>")
    );

    private static final NavItem USERS = new NavItem("/users", "Users", ADMIN,
            "<path d='M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2'/><circle cx='9' cy='7' r='4'/>"
                    + "<path d='M22 21v-2a4 4 0 0 0-3-3.87'/><path d='M16 3.13a4 4 0 0 1 0 7.75'/>");

    /** The Users section only appears for administrators. */
    private static List<NavItem> navFor(UserAccount user) {
        if (user == null || !user.isAdmin()) {
            return NAV;
        }
        var items = new ArrayList<>(NAV);
        items.add(USERS);
        return items;
    }

    private static String sidebar(String activePath, UserAccount user, String theme) {
        var nav = new StringBuilder();
        String openGroup = null;
        for (NavItem item : navFor(user)) {
            if (!item.group().equals(openGroup)) {
                if (openGroup != null) {
                    nav.append("</div>");
                }
                nav.append("<p class=\"navsection\">").append(esc(item.group())).append("</p><div class=\"navgroup\">");
                openGroup = item.group();
            }
            boolean active = item.path().equals(activePath);
            nav.append("<a class=\"navlink").append(active ? " active" : "").append('"')
                    .append(active ? " aria-current=\"page\"" : "")
                    .append(" href=\"").append(esc(item.path())).append("\">")
                    .append(icon(item.glyph())).append("<span>").append(esc(item.label()))
                    .append("</span></a>");
        }
        if (openGroup != null) {
            nav.append("</div>");
        }

        var who = new StringBuilder();
        if (user != null) {
            who.append("<div class=\"who\"><span class=\"whoname\">").append(esc(user.displayName()))
                    .append("</span><span class=\"whorole\">")
                    .append(esc(sentence(user.role().name()))).append("</span></div>");
        }

        return "<aside class=\"sidebar\"><div class=\"brand\"><span class=\"mark\">WC</span>"
                + "<span class=\"brandname\">Warehouse Control</span></div>"
                + "<nav aria-label=\"Sections\">" + nav + "</nav>"
                + "<div class=\"sidefoot\">" + who + themeToggle(theme, activePath, true)
                + "<a class=\"navlink signout\" href=\"/logout\">"
                + icon("<path d='M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4'/><path d='m16 17 5-5-5-5'/><path d='M21 12H9'/>")
                + "<span>Sign out</span></a></div></aside>";
    }

    /** ADMIN -> Admin, so the interface is not shouting in capitals. */
    private static String sentence(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.charAt(0) + raw.substring(1).toLowerCase();
    }

    // ---------- Page shells ----------

    public static String page(String theme, String title, String activePath,
                              UserAccount user, String notice, String error, String body) {
        var banner = new StringBuilder();
        if (notice != null && !notice.isBlank()) {
            banner.append(flash("ok", notice));
        }
        if (error != null && !error.isBlank()) {
            banner.append(flash("bad", error));
        }

        return """
                <!DOCTYPE html>
                <html lang="en" data-theme="%s">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s · Warehouse Control</title>
                <link rel="stylesheet" href="/app.css">
                </head>
                <body>
                <a class="skip" href="#main">Skip to content</a>
                <div class="shell">
                %s
                <main class="content" id="main">
                <h1>%s</h1>
                %s
                %s
                </main>
                </div>
                </body>
                </html>
                """.formatted(theme(theme), esc(title), sidebar(activePath, user, theme(theme)),
                esc(title), banner, body);
    }

    public static String loginPage(String theme, String error, String notice) {
        var banner = new StringBuilder();
        if (notice != null && !notice.isBlank()) {
            banner.append(flash("ok", notice));
        }
        if (error != null && !error.isBlank()) {
            banner.append(flash("bad", error));
        }
        return """
                <!DOCTYPE html>
                <html lang="en" data-theme="%s">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>Sign in · Warehouse Control</title>
                <link rel="stylesheet" href="/app.css">
                </head>
                <body class="centered">
                <div class="login">
                  <div class="brand"><span class="mark">WC</span><span class="brandname">Warehouse Control</span></div>
                  <div class="card">
                    <form method="post" action="/login">
                      <h1>Sign in</h1>
                      <p class="muted">Use the account your administrator set up</p>
                      %s
                      <label>Username
                        <input name="username" autocomplete="username" autofocus required>
                      </label>
                      <label>Password
                        <input type="password" name="password" autocomplete="current-password" required>
                      </label>
                      <button class="primary" type="submit">Sign in</button>
                    </form>
                  </div>
                  %s
                </div>
                </body>
                </html>
                """.formatted(theme(theme), banner, themeToggle(theme(theme), "/login", false));
    }

    private static String flash(String kind, String text) {
        String glyph = "ok".equals(kind)
                ? "<path d='m20 6-11 11-5-5'/>"
                : "<circle cx='12' cy='12' r='9'/><path d='M12 8v5'/><path d='M12 16h.01'/>";
        return "<p class=\"flash " + kind + "\">" + icon(glyph) + "<span>" + esc(text) + "</span></p>";
    }

    // ---------- Pieces ----------

    /**
     * Status pill. The word itself carries the meaning, so the colour is a second
     * cue rather than the only one, and the match is on how the status reads
     * rather than on one exact spelling.
     */
    public static String badge(String text) {
        String t = text == null ? "" : text.trim();
        String upper = t.toUpperCase();
        String kind;
        if (upper.startsWith("EXPIRED") || upper.equals("OUT OF STOCK")
                || upper.equals("CANCELLED") || upper.equals("DISABLED")
                || upper.equals("INACTIVE")) {
            kind = "bad";
        } else if (upper.startsWith("EXPIRES") || upper.equals("LOW STOCK")
                || upper.equals("EXPIRING SOON") || upper.equals("PENDING")
                || daysLeft(upper)) {
            kind = "warn";
        } else if (upper.equals("ADMIN") || upper.equals("STAFF")) {
            kind = "neutral";
        } else {
            kind = "good";
        }
        return "<span class=\"badge " + kind + "\">" + esc(sentence(t)) + "</span>";
    }

    /** True for a countdown like "4d left", which always means expiry is close. */
    private static boolean daysLeft(String upper) {
        return upper.endsWith("D LEFT");
    }

    /** A SKU, set like the printed label on the bin it came from. */
    public static String sku(String id) {
        return "<span class=\"sku\">" + esc(id) + "</span>";
    }

    public static String stat(String label, String value, String sub) {
        return "<div class=\"stat\"><span class=\"statlabel\">" + esc(label)
                + "</span><strong class=\"statvalue\">" + esc(value)
                + "</strong><span class=\"statsub\">" + esc(sub) + "</span></div>";
    }

    /** Same card, tinted when the number is one somebody has to act on. */
    public static String statAlert(String label, String value, String sub, String kind) {
        String tone = value.equals("0") ? "clear" : kind;
        return "<div class=\"stat alert " + tone + "\"><span class=\"statlabel\">" + esc(label)
                + "</span><strong class=\"statvalue\">" + esc(value)
                + "</strong><span class=\"statsub\">" + esc(sub) + "</span></div>";
    }

    /** Quiet one-line status, used for things that are usually fine. */
    public static String statusLine(boolean ok, String text) {
        return "<p class=\"statusline " + (ok ? "ok" : "bad") + "\"><span class=\"dot\"></span>"
                + esc(text) + "</p>";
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
            /* One slate ramp, three text roles, one stock-green accent. Dark is the
               default; the light values replace it when the page carries
               data-theme="light", which the browser's cookie decides. */
            :root {
              color-scheme: dark;
              --bg: #0e1116; --surface: #151a21; --surface-2: #1b212a;
              --line: rgba(226,232,240,.11);
              --ink: #e6ebf2; --ink-2: #a7b2c2; --ink-3: #7d8a9d;
              --accent: #2fbf7e; --on-accent: #052c1c;
              --good: #34d399; --warn: #e0a33e; --bad: #f0756a;
              --tint-good: rgba(52,211,153,.14);
              --tint-warn: rgba(224,163,62,.14);
              --tint-bad: rgba(240,117,106,.14);
              --tint-neutral: rgba(167,178,194,.14);
              --shadow: none;
              --s1: 4px; --s2: 8px; --s3: 12px; --s4: 16px; --s5: 20px; --s6: 24px; --s8: 32px;
              --r-control: 8px; --r-card: 12px; --r-panel: 16px;
              --ease: cubic-bezier(.2,0,0,1);
            }
            :root[data-theme="light"] {
              color-scheme: light;
              --bg: #f6f8fa; --surface: #ffffff; --surface-2: #eef2f7;
              --line: rgba(15,23,42,.13);
              --ink: #111827; --ink-2: #45505f; --ink-3: #697585;
              --accent: #0f7a52; --on-accent: #ffffff;
              --good: #0f7a52; --warn: #8a5a00; --bad: #b3261e;
              --tint-good: rgba(15,122,82,.11);
              --tint-warn: rgba(138,90,0,.13);
              --tint-bad: rgba(179,38,30,.10);
              --tint-neutral: rgba(105,117,133,.13);
              --shadow: 0 1px 2px rgba(16,24,40,.06);
            }

            * { box-sizing: border-box; }
            body {
              margin: 0; background: var(--bg); color: var(--ink);
              font: 15px/1.5 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif;
              -webkit-font-smoothing: antialiased;
            }
            .skip {
              position: absolute; left: -9999px; top: var(--s2); padding: var(--s2) var(--s3);
              background: var(--surface); color: var(--ink); border-radius: var(--r-control); z-index: 10;
            }
            .skip:focus { left: var(--s2); }
            :focus-visible { outline: 2px solid var(--accent); outline-offset: 2px; }

            /* ---------- App shell ---------- */
            .shell { display: grid; grid-template-columns: 248px minmax(0, 1fr); min-height: 100vh; }
            .sidebar {
              display: flex; flex-direction: column; gap: var(--s6);
              padding: var(--s5) var(--s4); background: var(--surface);
              border-right: 1px solid var(--line); position: sticky; top: 0; height: 100vh;
            }
            .brand { display: flex; align-items: center; gap: var(--s2); }
            .mark {
              display: grid; place-items: center; width: 28px; height: 28px; flex: none;
              border-radius: var(--r-control); background: var(--accent); color: var(--on-accent);
              font-size: 12px; font-weight: 600; letter-spacing: .02em;
            }
            .brandname { font-weight: 500; }
            .sidebar nav { display: flex; flex-direction: column; gap: var(--s5); }
            .navsection {
              margin: 0 0 var(--s2); padding: 0 var(--s2);
              color: var(--ink-3); font-size: 12px;
            }
            .navgroup { display: flex; flex-direction: column; gap: var(--s1); }
            .navlink {
              display: flex; align-items: center; gap: 10px; min-height: 36px;
              padding: 0 var(--s2); border-radius: var(--r-control);
              color: var(--ink-2); text-decoration: none; font-size: 14px;
              transition: background-color .15s var(--ease), color .15s var(--ease);
            }
            .navlink:hover { background: var(--surface-2); color: var(--ink); }
            .navlink.active { background: var(--surface-2); color: var(--ink); box-shadow: inset 2px 0 0 var(--accent); }
            .ico { width: 16px; height: 16px; flex: none; }
            .sidefoot {
              margin-top: auto; display: flex; flex-direction: column; gap: var(--s1);
              padding-top: var(--s4); border-top: 1px solid var(--line);
            }
            .who { display: flex; flex-direction: column; padding: 0 var(--s2) var(--s2); }
            .whoname { font-size: 14px; }
            .whorole { color: var(--ink-3); font-size: 12px; }
            .themeform { display: block; }
            .themeform button.wide {
              display: flex; align-items: center; gap: 10px; width: 100%;
              min-height: 36px; padding: 0 var(--s2); font-size: 14px; font-weight: 400;
            }

            /* ---------- Content ---------- */
            .content { padding: var(--s8) var(--s8) 64px; max-width: 1440px; }
            h1 { font-size: 24px; font-weight: 500; margin: 0 0 var(--s6); letter-spacing: -.01em; }
            h2 { font-size: 16px; font-weight: 500; margin: var(--s8) 0 var(--s4); }
            .muted { color: var(--ink-3); font-size: 13px; }
            .card {
              background: var(--surface); border: 1px solid var(--line);
              border-radius: var(--r-card); padding: var(--s5); box-shadow: var(--shadow);
            }

            /* ---------- Stats ---------- */
            .statgrid {
              display: grid; gap: var(--s3);
              grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
            }
            .stat {
              display: flex; flex-direction: column; gap: var(--s1);
              background: var(--surface); border: 1px solid var(--line);
              border-radius: var(--r-card); padding: var(--s4) var(--s5); box-shadow: var(--shadow);
            }
            .statlabel { color: var(--ink-3); font-size: 13px; }
            .statvalue {
              font-size: 28px; font-weight: 500; letter-spacing: -.02em;
              font-variant-numeric: tabular-nums;
            }
            .statsub { color: var(--ink-3); font-size: 12px; }
            .stat.alert.warn { border-color: color-mix(in srgb, var(--warn) 40%, var(--line)); }
            .stat.alert.warn .statvalue { color: var(--warn); }
            .stat.alert.bad { border-color: color-mix(in srgb, var(--bad) 40%, var(--line)); }
            .stat.alert.bad .statvalue { color: var(--bad); }
            .stat.alert.clear .statvalue { color: var(--ink-3); }
            /* Counts sit directly above the rows they count, so they stay close. */
            .statgrid + .tablewrap, .statgrid + p { margin-top: var(--s3); }

            /* ---------- Tables ---------- */
            .tablewrap {
              overflow-x: auto; border: 1px solid var(--line);
              border-radius: var(--r-card); background: var(--surface); box-shadow: var(--shadow);
            }
            /* Grows past the wrapper rather than squeezing columns into wraps;
               the wrapper then scrolls sideways on a narrow screen. */
            table { width: auto; min-width: 100%; border-collapse: collapse; font-size: 14px; }
            th, td { text-align: left; padding: 10px var(--s4); border-bottom: 1px solid var(--line); }
            th { color: var(--ink-3); font-weight: 400; font-size: 13px; white-space: nowrap; }
            tbody tr:last-child td, tr:last-child td { border-bottom: 0; }
            tbody tr:hover td { background: var(--surface-2); }
            td.num, th.num {
              text-align: right; white-space: nowrap; font-variant-numeric: tabular-nums;
            }
            td.date, th.date { white-space: nowrap; }
            .sku {
              font-family: ui-monospace, "SF Mono", Menlo, Consolas, monospace;
              font-size: 13px; color: var(--ink-2); white-space: nowrap;
            }
            .hash {
              font-family: ui-monospace, "SF Mono", Menlo, Consolas, monospace;
              font-size: 12px; color: var(--ink-3);
            }
            .rowactions {
              display: flex; gap: var(--s1); justify-content: flex-end; white-space: nowrap;
            }

            /* ---------- Status ---------- */
            .badge {
              display: inline-block; padding: 2px var(--s2); border-radius: 999px;
              font-size: 12px; white-space: nowrap;
            }
            .badge.good { background: var(--tint-good); color: var(--good); }
            .badge.warn { background: var(--tint-warn); color: var(--warn); }
            .badge.bad  { background: var(--tint-bad);  color: var(--bad); }
            .badge.neutral { background: var(--tint-neutral); color: var(--ink-2); }
            .statusline {
              display: flex; align-items: center; gap: var(--s2);
              margin: 0; color: var(--ink-2); font-size: 13px;
            }
            .statusline .dot { width: 8px; height: 8px; border-radius: 50%; flex: none; }
            .statusline.ok .dot { background: var(--good); }
            .statusline.bad .dot { background: var(--bad); }
            .statusline.bad { color: var(--bad); }
            .flash {
              display: flex; align-items: center; gap: var(--s2);
              padding: 10px var(--s4); border-radius: var(--r-control);
              font-size: 14px; margin: 0 0 var(--s4);
            }
            .flash.ok  { background: var(--tint-good); color: var(--good); }
            .flash.bad { background: var(--tint-bad);  color: var(--bad); }

            /* ---------- Forms and controls ---------- */
            form.grid {
              display: grid; grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
              gap: var(--s4); align-items: end;
            }
            label { display: flex; flex-direction: column; gap: var(--s1); font-size: 13px; color: var(--ink-3); }
            input, select, textarea {
              background: var(--bg); border: 1px solid var(--line); color: var(--ink);
              border-radius: var(--r-control); padding: var(--s2) 10px; font: inherit; width: 100%;
              transition: border-color .15s var(--ease);
            }
            :root[data-theme="light"] input,
            :root[data-theme="light"] select,
            :root[data-theme="light"] textarea { background: var(--surface); }
            input:hover, select:hover { border-color: var(--ink-3); }
            input[readonly] { color: var(--ink-3); }
            button {
              display: inline-flex; align-items: center; justify-content: center; gap: var(--s2);
              border: 1px solid transparent; border-radius: var(--r-control);
              padding: var(--s2) var(--s3); font: inherit; font-size: 14px; font-weight: 500;
              cursor: pointer; background: var(--surface-2); color: var(--ink); min-height: 36px;
              transition: background-color .15s var(--ease), border-color .15s var(--ease), color .15s var(--ease);
            }
            button:hover { background: color-mix(in srgb, var(--ink) 10%, var(--surface-2)); }
            button:active { transform: translateY(1px); }
            button.primary { background: var(--accent); color: var(--on-accent); }
            button.primary:hover { background: color-mix(in srgb, var(--accent) 85%, #000); }
            button.ghost { background: transparent; border-color: var(--line); color: var(--ink-2); }
            button.ghost:hover { background: var(--surface-2); color: var(--ink); }
            /* Stays red so it reads as destructive, but loses the box: a table of
               fifteen outlined Delete buttons is louder than the data. */
            button.danger { background: transparent; border-color: transparent; color: var(--bad); }
            button.danger:hover { background: var(--tint-bad); }
            button.small { min-height: 28px; padding: 0 10px; font-size: 13px; font-weight: 400; }
            .linkbtn {
              display: inline-flex; align-items: center; min-height: 28px; padding: 0 10px;
              border-radius: var(--r-control); color: var(--ink-2); text-decoration: none; font-size: 13px;
              transition: background-color .15s var(--ease), color .15s var(--ease);
            }
            .linkbtn:hover { background: var(--surface-2); color: var(--ink); }
            .inline { display: inline; }
            .toolbar {
              display: flex; gap: var(--s2); flex-wrap: wrap; align-items: center;
              margin-bottom: var(--s4);
            }
            .toolbar form { display: flex; gap: var(--s2); }
            .toolbar input { min-width: 260px; }
            .pill {
              display: inline-flex; align-items: center; min-height: 36px; padding: 0 var(--s3);
              border: 1px solid var(--line); border-radius: var(--r-control);
              color: var(--ink-2); text-decoration: none; font-size: 14px;
              transition: background-color .15s var(--ease), color .15s var(--ease);
            }
            .pill:hover { background: var(--surface-2); color: var(--ink); }
            .pill.active { background: var(--surface-2); color: var(--ink); border-color: var(--ink-3); }

            /* ---------- Sign in ---------- */
            body.centered { display: grid; place-items: center; min-height: 100vh; padding: var(--s6); }
            .login { width: min(360px, 100%); display: flex; flex-direction: column; gap: var(--s4); }
            .login .card { padding: var(--s6); }
            /* Scoped to the card: the theme toggle is a form inside .login too. */
            .login .card form { display: flex; flex-direction: column; gap: var(--s4); }
            .login h1 { margin: 0; font-size: 20px; }
            .login .muted { margin: calc(var(--s3) * -1) 0 0; }
            .login .themeform { display: flex; justify-content: center; }

            /* ---------- Narrow screens ---------- */
            @media (max-width: 860px) {
              .shell { grid-template-columns: minmax(0, 1fr); }
              .sidebar {
                position: static; height: auto; border-right: 0;
                border-bottom: 1px solid var(--line); gap: var(--s4);
              }
              .sidebar nav { flex-direction: row; flex-wrap: wrap; gap: var(--s3); }
              .navsection { display: none; }
              .navgroup { flex-direction: row; flex-wrap: wrap; }
              .sidefoot { flex-direction: row; align-items: center; flex-wrap: wrap; gap: var(--s3); }
              .who { padding: 0; }
              .themeform { display: inline-block; }
              .themeform button.wide { width: auto; }
              .content { padding: var(--s5) var(--s4) 48px; }
            }

            @media (prefers-reduced-motion: reduce) {
              * { transition: none !important; }
              button:active { transform: none; }
            }
            """;
}
