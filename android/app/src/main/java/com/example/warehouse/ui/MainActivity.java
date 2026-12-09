package com.example.warehouse.ui;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.view.GravityCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

import com.example.warehouse.R;
import com.example.warehouse.data.WarehouseRepository;
import com.example.warehouse.model.CsvExporter;
import com.example.warehouse.ui.copilot.CopilotBottomSheet;
import com.example.warehouse.ui.forecast.ForecastFragment;
import com.example.warehouse.ui.inventory.InventoryFragment;
import com.example.warehouse.ui.ledger.LedgerFragment;
import com.example.warehouse.ui.orders.OrdersFragment;
import com.example.warehouse.ui.overview.OverviewFragment;
import com.example.warehouse.ui.partners.PartnersFragment;
import com.example.warehouse.ui.security.SecuritySyncFragment;
import com.example.warehouse.ui.smartops.SmartOpsFragment;
import com.example.warehouse.ui.twin.FloorTwinFragment;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.navigation.NavigationView;
import com.google.android.material.snackbar.Snackbar;

/**
 * Single-activity Material 3 shell coordinating drawer + bottom navigation,
 * theme switching, CSV sharing, Copilot, and demo reset.
 */
public class MainActivity extends AppCompatActivity {

    public enum NavSection {
        OVERVIEW(R.id.nav_overview, "Overview"),
        DIGITAL_TWIN(R.id.nav_twin, "Floor Twin"),
        INVENTORY(R.id.nav_inventory, "Inventory"),
        ORDERS(R.id.nav_orders, "Orders"),
        LEDGER(R.id.nav_ledger, "Stock Ledger"),
        INTELLIGENCE(R.id.nav_smart_ops, "Smart Ops"),
        FORECAST(R.id.nav_forecast, "Forecast Lab"),
        SECURITY_API(R.id.nav_security, "Security & Sync"),
        PARTNERS(R.id.nav_partners, "Suppliers & Hubs");

        public final int menuId;
        public final String title;

        NavSection(int menuId, String title) {
            this.menuId = menuId;
            this.title = title;
        }

        public static NavSection fromMenuId(int id) {
            for (var s : values()) {
                if (s.menuId == id) return s;
            }
            return OVERVIEW;
        }
    }

    /** Set by LoginActivity so the shell can say how the sign-in went. */
    public static final String EXTRA_SIGN_IN_NOTE = "sign_in_note";

    private static final String PREFS = "wm_prefs";
    private static final String KEY_DARK = "dark_mode";
    private static final String KEY_SECTION = "active_section";

    private DrawerLayout drawerLayout;
    private MaterialToolbar toolbar;
    private BottomNavigationView bottomNav;
    private NavigationView drawerNav;
    private WarehouseRepository repo;
    private NavSection currentSection = NavSection.OVERVIEW;
    private String pendingFocusSku;
    private String pendingOrderId;
    private String pendingBudget;
    private boolean syncingSelection = false;
    private ConnectivityManager.NetworkCallback networkCallback;
    private boolean lastKnownOnline = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean dark = prefs.getBoolean(KEY_DARK, false);
        AppCompatDelegate.setDefaultNightMode(
                dark ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);

        super.onCreate(savedInstanceState);

        repo = new WarehouseRepository(this);
        if (!repo.isSignedIn()) {
            // Nobody is signed in on this phone, so there is nothing to show yet.
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);
        drawerLayout = findViewById(R.id.drawer_layout);
        toolbar = findViewById(R.id.top_app_bar);
        bottomNav = findViewById(R.id.bottom_nav);
        drawerNav = findViewById(R.id.nav_view);

        var appBar = findViewById(R.id.app_bar_layout);
        ViewCompat.setOnApplyWindowInsetsListener(drawerLayout, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            appBar.setPadding(bars.left, bars.top, bars.right, 0);
            bottomNav.setPadding(bars.left, 0, bars.right, bars.bottom);
            return insets;
        });

        toolbar.setNavigationOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.START));
        toolbar.setOnMenuItemClickListener(this::onToolbarMenuClick);

        bottomNav.setOnItemSelectedListener(item -> {
            if (!syncingSelection) {
                navigateToSection(NavSection.fromMenuId(item.getItemId()), null);
            }
            return true;
        });
        bottomNav.setOnItemReselectedListener(item -> {
            NavSection target = NavSection.fromMenuId(item.getItemId());
            if (!syncingSelection && currentSection != target) {
                navigateToSection(target, null);
            }
        });

        drawerNav.setNavigationItemSelectedListener(item -> {
            drawerLayout.closeDrawer(GravityCompat.START);
            navigateToSection(NavSection.fromMenuId(item.getItemId()), null);
            return true;
        });

        if (savedInstanceState == null) {
            navigateToSection(NavSection.OVERVIEW, null);
        } else {
            String savedName = savedInstanceState.getString(KEY_SECTION, NavSection.OVERVIEW.name());
            try {
                syncSectionChrome(NavSection.valueOf(savedName));
            } catch (IllegalArgumentException ignored) {
                syncSectionChrome(NavSection.OVERVIEW);
            }
        }
        updateConnectionSubtitle();
        autoConnect();
        watchForNetworkChanges();

        String signInNote = getIntent().getStringExtra(EXTRA_SIGN_IN_NOTE);
        var user = repo.signedInUser();
        if (signInNote != null && user != null) {
            showSnack(signInNote + " as " + user.displayName());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (repo == null) {
            return;
        }
        // An admin may have disabled this account while the app was in the
        // background; the next sync notices and sends us back to sign-in.
        if (!repo.isSignedIn()) {
            returnToSignIn(null);
            return;
        }
        updateConnectionSubtitle();
        autoConnect();
    }

    /** Sends the user back to the sign-in screen, optionally saying why. */
    private void returnToSignIn(String reason) {
        Intent intent = new Intent(this, LoginActivity.class);
        if (reason != null) {
            intent.putExtra(EXTRA_SIGN_IN_NOTE, reason);
        }
        startActivity(intent);
        finish();
    }

    private void confirmSignOut() {
        var user = repo.signedInUser();
        String who = user == null ? "this account" : user.displayName();
        int queued = repo.pendingSyncCount();
        String warning = queued == 0
                ? ""
                : "\n\n" + queued + " change(s) are still waiting to upload. They stay on this phone "
                        + "and will upload after the next sign-in.";
        new AlertDialog.Builder(this)
                .setTitle("Sign out " + who + "?")
                .setMessage("This phone will forget the saved password, so the next sign-in needs a connection."
                        + warning)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign out", (d, w) ->
                        repo.signOutAsync((ignored, err) -> {
                            if (!isFinishing() && !isDestroyed()) {
                                returnToSignIn("Signed out");
                            }
                        }))
                .show();
    }

    @Override
    protected void onDestroy() {
        if (networkCallback != null) {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm != null) {
                cm.unregisterNetworkCallback(networkCallback);
            }
            networkCallback = null;
        }
        super.onDestroy();
    }

    /**
     * Finds a server and syncs without the user doing anything. Safe to call
     * often: it does nothing if the user chose to work offline.
     */
    private void autoConnect() {
        if (repo == null) {
            return;
        }
        repo.autoConnectAsync((source, error) -> {
            if (isFinishing() || isDestroyed()) {
                return;
            }
            boolean online = error == null && source != null;
            updateConnectionSubtitle(online);
            if (online) {
                refreshLocalViews();
                if (!lastKnownOnline) {
                    showSnack("Connected automatically to " + source);
                }
            }
            lastKnownOnline = online;
        });
    }

    /** Wi-Fi or mobile data coming back is our cue to upload anything queued. */
    private void watchForNetworkChanges() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm == null) {
            return;
        }
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                runOnUiThread(MainActivity.this::autoConnect);
            }

            @Override
            public void onLost(@NonNull Network network) {
                runOnUiThread(() -> {
                    lastKnownOnline = false;
                    updateConnectionSubtitle(false);
                });
            }
        };
        try {
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            networkCallback = null;
        }
    }

    private void showSnack(String message) {
        View root = findViewById(R.id.fragment_container);
        if (root != null) {
            Snackbar.make(root, message, Snackbar.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString(KEY_SECTION, currentSection.name());
    }

    private boolean onToolbarMenuClick(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_copilot) {
            openCopilot();
            return true;
        } else if (id == R.id.action_sync_server) {
            if (repo.isServerMode()) {
                syncWithServer(true);
            } else {
                navigateToSection(NavSection.SECURITY_API, null);
                Snackbar.make(findViewById(R.id.fragment_container),
                        "Tap Sync now to look for a server", Snackbar.LENGTH_SHORT).show();
            }
            return true;
        } else if (id == R.id.action_theme) {
            toggleTheme();
            return true;
        } else if (id == R.id.action_export_products) {
            exportCsv("warehouse-inventory.csv", CsvExporter.exportProducts(repo.getAllProducts()));
            return true;
        } else if (id == R.id.action_export_ledger) {
            exportCsv("warehouse-ledger.csv", CsvExporter.exportMovements(repo.getAllMovementsChronological()));
            return true;
        } else if (id == R.id.action_reset_demo) {
            confirmResetDemo();
            return true;
        } else if (id == R.id.action_sign_out) {
            confirmSignOut();
            return true;
        }
        return false;
    }

    public void openCopilot() {
        CopilotBottomSheet.show(this, repo);
    }

    private void toggleTheme() {
        SharedPreferences prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        boolean next = !prefs.getBoolean(KEY_DARK, false);
        prefs.edit().putBoolean(KEY_DARK, next).apply();
        AppCompatDelegate.setDefaultNightMode(
                next ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
    }

    private void confirmResetDemo() {
        if (repo.isServerMode()) {
            new AlertDialog.Builder(this)
                    .setTitle("Connected to Laptop Server")
                    .setMessage("Switch to Standalone Mode in Security & Sync first, or reset sample data from the laptop desktop app.")
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Restore Sample Data?")
                .setMessage("Restores sample warehouses, suppliers, products, orders, and stock history.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Restore", (d, w) -> {
                    repo.resetDemoData();
                    refreshAll();
                    Snackbar.make(findViewById(R.id.fragment_container), "Sample data restored", Snackbar.LENGTH_SHORT).show();
                })
                .show();
    }

    private void exportCsv(String filename, String content) {
        try {
            File dir = new File(getCacheDir(), "exports");
            if (!dir.exists() && !dir.mkdirs()) {
                throw new IllegalStateException("Cannot create exports cache directory");
            }
            File out = new File(dir, filename);
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(content.getBytes(StandardCharsets.UTF_8));
            }
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", out);
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/csv");
            share.putExtra(Intent.EXTRA_STREAM, uri);
            share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(share, "Share " + filename));
        } catch (Exception e) {
            Snackbar.make(findViewById(R.id.fragment_container), "Export failed: " + e.getMessage(), Snackbar.LENGTH_LONG).show();
        }
    }

    private void syncSectionChrome(NavSection section) {
        this.currentSection = section;
        toolbar.setTitle(section.title);

        syncingSelection = true;
        drawerNav.setCheckedItem(section.menuId);
        if (bottomNav.getMenu().findItem(section.menuId) != null) {
            bottomNav.getMenu().setGroupCheckable(0, true, true);
            bottomNav.setSelectedItemId(section.menuId);
        } else {
            bottomNav.getMenu().setGroupCheckable(0, false, true);
        }
        syncingSelection = false;
    }

    public void navigateToSection(NavSection section, String focusSku) {
        this.pendingFocusSku = focusSku;
        syncSectionChrome(section);

        Fragment fragment = createFragment(section);
        getSupportFragmentManager().beginTransaction()
                .replace(R.id.fragment_container, fragment)
                .commit();
    }

    public void setPendingSmartOpsAction(String orderId, String budget) {
        this.pendingOrderId = orderId;
        this.pendingBudget = budget;
    }

    public String consumePendingFocusSku() {
        String s = pendingFocusSku;
        pendingFocusSku = null;
        return s;
    }

    public String consumePendingOrderId() {
        String s = pendingOrderId;
        pendingOrderId = null;
        return s;
    }

    public String consumePendingBudget() {
        String s = pendingBudget;
        pendingBudget = null;
        return s;
    }

    private void syncWithServer(boolean showToast) {
        repo.syncFromServerAsync((ok, err) -> {
            if (isFinishing() || isDestroyed()) return;
            if (err instanceof com.example.warehouse.data.RemoteWarehouseClient.SessionExpiredException) {
                returnToSignIn("Your session ended: " + err.getMessage());
                return;
            }
            updateConnectionSubtitle(err == null && Boolean.TRUE.equals(ok));
            if (err != null) {
                if (showToast) {
                    Snackbar.make(findViewById(R.id.fragment_container),
                            "Sync failed: " + err.getMessage(), Snackbar.LENGTH_LONG).show();
                }
            } else if (Boolean.TRUE.equals(ok)) {
                refreshLocalViews();
                if (showToast) {
                    Snackbar.make(findViewById(R.id.fragment_container),
                            "Synced with laptop server", Snackbar.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void updateConnectionSubtitle() {
        updateConnectionSubtitle(true);
    }

    private void updateConnectionSubtitle(boolean reachable) {
        if (toolbar == null || repo == null) return;
        int queued = repo.pendingSyncCount();
        String waiting = queued == 0 ? "" : " · " + queued + " waiting to upload";
        var user = repo.signedInUser();
        String who = user == null ? "" : user.displayName() + " · ";
        if (!repo.isServerMode()) {
            toolbar.setSubtitle(who + "Offline · Saved on phone" + waiting);
        } else {
            toolbar.setSubtitle(who + (reachable ? "Online · Synced" : "Offline · Server unreachable") + waiting);
        }
    }

    private void refreshLocalViews() {
        Fragment current = getSupportFragmentManager().findFragmentById(R.id.fragment_container);
        if (current instanceof RefreshableFragment rf) {
            rf.refreshData();
        }
    }

    public void refreshAll() {
        updateConnectionSubtitle();
        refreshLocalViews();
    }

    private Fragment createFragment(NavSection section) {
        return switch (section) {
            case OVERVIEW -> new OverviewFragment();
            case DIGITAL_TWIN -> new FloorTwinFragment();
            case INVENTORY -> new InventoryFragment();
            case ORDERS -> new OrdersFragment();
            case LEDGER -> new LedgerFragment();
            case INTELLIGENCE -> new SmartOpsFragment();
            case FORECAST -> new ForecastFragment();
            case SECURITY_API -> new SecuritySyncFragment();
            case PARTNERS -> new PartnersFragment();
        };
    }
}
