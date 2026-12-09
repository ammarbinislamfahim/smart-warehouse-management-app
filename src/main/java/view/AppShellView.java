package view;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Circle;
import javafx.util.Duration;
import view.ResponsiveLayout.Breakpoint;

/**
 * Responsive enterprise App Shell supporting Desktop (>=1024px), Tablet (680-1023px),
 * and Phone (<680px) screens with collapsible drawer navigation and bottom mobile bar.
 */
public class AppShellView {
    public enum NavSection {
        OVERVIEW("Overview", "Live analytics, health metrics, and warehouse capacity"),
        DIGITAL_TWIN("Digital twin", "Interactive 3D warehouse replica: orbit racks, simulate picks, and act on bins"),
        FORECAST("Forecast lab", "Monte Carlo demand simulation and supply crisis stress test"),
        INVENTORY("Inventory", "Manage SKUs, bin locations, expiry dates, and barcode labels"),
        ORDERS("Orders", "Inbound purchase orders and outbound dispatch fulfillment"),
        LEDGER("Stock ledger", "Verified stock audit trail and adjustments"),
        INTELLIGENCE("Smart ops", "ABC/EOQ analytics, restock planning, and pick routing"),
        SECURITY_API("Security & Sync", "Anomaly radar and handheld scanner sync"),
        SUPPLIERS("Suppliers", "Vendor directory, lead times, and supply contacts"),
        WAREHOUSES("Warehouses", "Storage hubs, managers, and capacity utilization");

        private final String title;
        private final String subtitle;

        NavSection(String title, String subtitle) {
            this.title = title;
            this.subtitle = subtitle;
        }

        public String title() {
            return title;
        }

        public String subtitle() {
            return subtitle;
        }
    }

    private final StackPane rootStack = new StackPane();
    private final BorderPane mainFrame = new BorderPane();
    private final StackPane contentHost = new StackPane();
    private final VBox sidebar;
    private final StackPane drawerOverlay = new StackPane();

    private final Map<NavSection, Button> navButtons = new LinkedHashMap<>();
    private final Map<NavSection, Button> mobileDockButtons = new LinkedHashMap<>();

    private final Button menuToggleButton = new Button("", Icons.menu());
    private final Label pageTitle = new Label(NavSection.OVERVIEW.title());
    private final Label pageSubtitle = new Label(NavSection.OVERVIEW.subtitle());

    public final Button copilotButton = new Button("Copilot  Ctrl+K");
    public final Button themeToggleButton = new Button("Dark");
    public final Button refreshButton = new Button("Refresh");
    public final Button primaryActionButton = new Button("Add product");
    public final Button viewportCycleButton = new Button("Desktop");
    public final Button signOutButton = new Button("Sign out");

    private final Label signedInLabel = new Label();

    private boolean darkMode = false;
    private Consumer<Boolean> onThemeChanged;

    private final HBox mobileDock = new HBox(4);
    private final Circle dbDot = new Circle(4);
    private final Label dbStatusLabel = new Label("Checking database");
    private final Label statusMessageLabel = new Label("Ready");
    private final Label statusMetaLabel = new Label("Currency: BDT (Tk)");

    private Breakpoint currentBreakpoint = Breakpoint.DESKTOP;

    public AppShellView() {
        sidebar = buildSidebar();
        drawerOverlay.getStyleClass().add("drawer-backdrop");
        drawerOverlay.setVisible(false);
        drawerOverlay.setManaged(false);
        drawerOverlay.setOnMouseClicked(e -> {
            if (e.getTarget() == drawerOverlay) {
                closeDrawer();
            }
        });

        var mainColumn = new BorderPane();
        mainColumn.getStyleClass().add("workspace-column");
        mainColumn.setMinWidth(0);
        mainColumn.setTop(buildTopBar());
        mainColumn.setCenter(contentHost);
        mainColumn.setBottom(buildBottomArea());
        contentHost.setMinWidth(0);
        contentHost.getStyleClass().add("workspace-content");

        mainFrame.getStyleClass().add("app-shell");
        mainFrame.setLeft(sidebar);
        mainFrame.setCenter(mainColumn);

        rootStack.getChildren().addAll(mainFrame, drawerOverlay);
        setActiveSection(NavSection.OVERVIEW);

        rootStack.widthProperty().addListener((obs, oldW, newW) -> applyBreakpoint(newW.doubleValue()));
    }

    public Parent getRoot() {
        return rootStack;
    }

    /** Shows who is signed in, so a shared workstation cannot be mistaken. */
    public void setSignedInUser(String name, String role) {
        signedInLabel.setText(name + " · " + role);
    }

    public void setOnThemeChanged(Consumer<Boolean> listener) {
        this.onThemeChanged = listener;
    }

    public boolean isDarkMode() {
        return darkMode;
    }

    public void toggleTheme() {
        darkMode = !darkMode;
        rootStack.getStyleClass().remove("dark-theme");
        if (darkMode) {
            rootStack.getStyleClass().add("dark-theme");
        }
        themeToggleButton.setText(darkMode ? "Light" : "Dark");
        if (onThemeChanged != null) {
            onThemeChanged.accept(darkMode);
        }
    }

    public void setContent(Node node) {
        contentHost.getChildren().setAll(node);
        node.setOpacity(0);
        node.setTranslateY(6);
        var curve = Interpolator.SPLINE(0.22, 1, 0.36, 1);
        var fade = new FadeTransition(Duration.millis(180), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        fade.setInterpolator(curve);

        var slide = new TranslateTransition(Duration.millis(180), node);
        slide.setFromY(6);
        slide.setToY(0);
        slide.setInterpolator(curve);

        new ParallelTransition(fade, slide).play();
    }

    public void setActiveSection(NavSection section) {
        pageTitle.setText(section.title());
        pageSubtitle.setText(section.subtitle());
        for (var entry : navButtons.entrySet()) {
            entry.getValue().getStyleClass().remove("nav-active");
            if (entry.getKey() == section) {
                entry.getValue().getStyleClass().add("nav-active");
            }
        }
        for (var entry : mobileDockButtons.entrySet()) {
            entry.getValue().getStyleClass().remove("dock-active");
            if (entry.getKey() == section) {
                entry.getValue().getStyleClass().add("dock-active");
            }
        }
        closeDrawer();
    }

    public Button navButton(NavSection section) {
        return navButtons.get(section);
    }

    public void setDbConnected(boolean connected) {
        setDbStatus(connected, connected ? "System online" : "System offline");
    }

    public void setDbStatus(boolean connected, String label) {
        dbDot.getStyleClass().removeAll("dot-ok", "dot-error");
        dbDot.getStyleClass().add(connected ? "dot-ok" : "dot-error");
        dbStatusLabel.setText(connected ? label : "Database offline");
    }

    public void showStatus(String message, boolean error) {
        statusMessageLabel.setText(message);
        statusMessageLabel.getStyleClass().removeAll("status-ok", "status-error");
        statusMessageLabel.getStyleClass().add(error ? "status-error" : "status-ok");
    }

    public Breakpoint getCurrentBreakpoint() {
        return currentBreakpoint;
    }

    public void setViewportLabel(String label) {
        viewportCycleButton.setText(label);
    }

    private void applyBreakpoint(double width) {
        if (width <= 0) {
            return;
        }
        Breakpoint next = Breakpoint.fromWidth(width);
        if (next == currentBreakpoint) {
            return;
        }
        currentBreakpoint = next;

        if (next == Breakpoint.DESKTOP) {
            closeDrawer();
            mainFrame.setLeft(sidebar);
            menuToggleButton.setVisible(false);
            menuToggleButton.setManaged(false);
            mobileDock.setVisible(false);
            mobileDock.setManaged(false);
            pageSubtitle.setVisible(true);
            pageSubtitle.setManaged(true);
            refreshButton.setVisible(true);
            refreshButton.setManaged(true);
            themeToggleButton.setVisible(true);
            themeToggleButton.setManaged(true);
            statusMetaLabel.setVisible(true);
            statusMetaLabel.setManaged(true);
            copilotButton.setText("Copilot  Ctrl+K");
            pageTitle.setStyle("");
        } else {
            mainFrame.setLeft(null);
            menuToggleButton.setVisible(true);
            menuToggleButton.setManaged(true);

            boolean isPhone = (next == Breakpoint.PHONE);
            mobileDock.setVisible(isPhone);
            mobileDock.setManaged(isPhone);
            pageSubtitle.setVisible(!isPhone);
            pageSubtitle.setManaged(!isPhone);
            refreshButton.setVisible(!isPhone);
            refreshButton.setManaged(!isPhone);
            themeToggleButton.setVisible(!isPhone);
            themeToggleButton.setManaged(!isPhone);
            statusMetaLabel.setVisible(!isPhone);
            statusMetaLabel.setManaged(!isPhone);
            copilotButton.setText(isPhone ? "AI" : "Copilot  Ctrl+K");
            if (isPhone) {
                viewportCycleButton.setText("View");
            }
            pageTitle.setStyle(isPhone ? "-fx-font-size: 14px;" : "");
        }
    }

    private void toggleDrawer() {
        if (drawerOverlay.isVisible()) {
            closeDrawer();
        } else {
            mainFrame.setLeft(null);
            drawerOverlay.getChildren().setAll(sidebar);
            StackPane.setAlignment(sidebar, Pos.CENTER_LEFT);
            drawerOverlay.setVisible(true);
            drawerOverlay.setManaged(true);
        }
    }

    private void closeDrawer() {
        if (drawerOverlay.isVisible()) {
            drawerOverlay.setVisible(false);
            drawerOverlay.setManaged(false);
            drawerOverlay.getChildren().clear();
            if (currentBreakpoint == Breakpoint.DESKTOP) {
                mainFrame.setLeft(sidebar);
            }
        }
    }

    private VBox buildSidebar() {
        var brandIconBox = new StackPane(Icons.warehouseBrand());
        brandIconBox.getStyleClass().add("brand-mark");

        var brandTitle = new Label("Warehouse Management");
        brandTitle.getStyleClass().add("brand-title");
        var brandSub = new Label("Operations & Supply Suite");
        brandSub.getStyleClass().add("brand-subtitle");
        var brandText = new VBox(2, brandTitle, brandSub);

        var brandRow = new HBox(10, brandIconBox, brandText);
        brandRow.setAlignment(Pos.CENTER_LEFT);
        brandRow.setPadding(new Insets(16, 16, 16, 16));
        brandRow.getStyleClass().add("brand-row");

        var opsLabel = new Label("Core operations");
        opsLabel.getStyleClass().add("nav-section-label");
        var opsGroup = new VBox(3,
                opsLabel,
                createNavButton(NavSection.OVERVIEW, Icons.overview()),
                createNavButton(NavSection.INVENTORY, Icons.inventory()),
                createNavButton(NavSection.ORDERS, Icons.orders()),
                createNavButton(NavSection.LEDGER, Icons.ledger())
        );
        opsGroup.setPadding(new Insets(12, 12, 6, 12));

        var techLabel = new Label("Analytics & Twin");
        techLabel.getStyleClass().add("nav-section-label");
        var techGroup = new VBox(3,
                techLabel,
                createNavButton(NavSection.DIGITAL_TWIN, Icons.digitalTwin()),
                createNavButton(NavSection.FORECAST, Icons.forecast()),
                createNavButton(NavSection.INTELLIGENCE, Icons.intelligence()),
                createNavButton(NavSection.SECURITY_API, Icons.securityApi())
        );
        techGroup.setPadding(new Insets(8, 12, 6, 12));

        var dirLabel = new Label("Directory");
        dirLabel.getStyleClass().add("nav-section-label");
        var dirGroup = new VBox(3,
                dirLabel,
                createNavButton(NavSection.SUPPLIERS, Icons.suppliers()),
                createNavButton(NavSection.WAREHOUSES, Icons.warehouses())
        );
        dirGroup.setPadding(new Insets(8, 12, 12, 12));

        var navContent = new VBox(opsGroup, techGroup, dirGroup);
        var navScroll = new ScrollPane(navContent);
        navScroll.setFitToWidth(true);
        navScroll.getStyleClass().add("overview-scroll");
        VBox.setVgrow(navScroll, Priority.ALWAYS);

        var envNote = new Label("Currency: BDT (Tk)");
        envNote.getStyleClass().add("sidebar-footnote");
        var footer = new HBox(8, dbDot, dbStatusLabel);
        footer.setAlignment(Pos.CENTER_LEFT);
        dbDot.getStyleClass().add("dot-ok");
        dbStatusLabel.getStyleClass().add("sidebar-db-label");

        var footerBox = new VBox(4, footer, envNote);
        footerBox.setPadding(new Insets(12, 16, 16, 16));
        footerBox.getStyleClass().add("sidebar-footer");

        var bar = new VBox(brandRow, navScroll, footerBox);
        bar.setPrefWidth(236);
        bar.setMinWidth(236);
        bar.setMaxWidth(236);
        bar.getStyleClass().add("sidebar");
        return bar;
    }

    private Button createNavButton(NavSection section, Region icon) {
        var btn = new Button(section.title(), icon);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.setAlignment(Pos.CENTER_LEFT);
        btn.setGraphicTextGap(10);
        btn.getStyleClass().add("nav-item");
        navButtons.put(section, btn);
        return btn;
    }

    private HBox buildTopBar() {
        menuToggleButton.getStyleClass().add("btn-ghost");
        menuToggleButton.setMinWidth(Region.USE_PREF_SIZE);
        menuToggleButton.setVisible(false);
        menuToggleButton.setManaged(false);
        menuToggleButton.setOnAction(e -> toggleDrawer());

        pageTitle.getStyleClass().add("page-title");
        pageSubtitle.getStyleClass().add("page-subtitle");
        var titles = new VBox(2, pageTitle, pageSubtitle);

        copilotButton.getStyleClass().add("btn-ghost");
        copilotButton.setMinWidth(Region.USE_PREF_SIZE);
        themeToggleButton.getStyleClass().add("btn-ghost");
        themeToggleButton.setMinWidth(Region.USE_PREF_SIZE);
        themeToggleButton.setOnAction(e -> toggleTheme());
        refreshButton.getStyleClass().add("btn-ghost");
        refreshButton.setMinWidth(Region.USE_PREF_SIZE);
        primaryActionButton.getStyleClass().add("btn-primary");
        primaryActionButton.setMinWidth(Region.USE_PREF_SIZE);

        signedInLabel.getStyleClass().add("status-meta");
        signOutButton.getStyleClass().add("btn-ghost");
        signOutButton.setMinWidth(Region.USE_PREF_SIZE);

        var bar = new HBox(8, menuToggleButton, titles, UiFormat.spacer(),
                signedInLabel, signOutButton,
                copilotButton, themeToggleButton, refreshButton, primaryActionButton);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(12, 16, 12, 16));
        bar.getStyleClass().add("topbar");
        return bar;
    }

    private VBox buildBottomArea() {
        statusMessageLabel.getStyleClass().add("status-ok");
        statusMetaLabel.getStyleClass().add("status-meta");

        var statusBar = new HBox(12, statusMessageLabel, UiFormat.spacer(), statusMetaLabel);
        statusBar.setAlignment(Pos.CENTER_LEFT);
        statusBar.setPadding(new Insets(7, 16, 7, 16));
        statusBar.getStyleClass().add("status-bar");

        // Compact bottom dock for Phone viewport (<680px)
        mobileDock.setAlignment(Pos.CENTER);
        mobileDock.setPadding(new Insets(6, 6, 8, 6));
        mobileDock.getStyleClass().add("mobile-dock");
        addDockButton(NavSection.OVERVIEW, "Home", Icons.overview());
        addDockButton(NavSection.DIGITAL_TWIN, "3D", Icons.digitalTwin());
        addDockButton(NavSection.INVENTORY, "Stock", Icons.inventory());
        addDockButton(NavSection.FORECAST, "AI", Icons.forecast());
        addDockButton(NavSection.SECURITY_API, "Sec", Icons.securityApi());
        mobileDock.setVisible(false);
        mobileDock.setManaged(false);

        return new VBox(statusBar, mobileDock);
    }

    private void addDockButton(NavSection section, String shortLabel, Region icon) {
        var btn = new Button(shortLabel, icon);
        btn.setMaxWidth(Double.MAX_VALUE);
        btn.getStyleClass().add("dock-btn");
        btn.setOnAction(e -> navButtons.get(section).fire());
        HBox.setHgrow(btn, Priority.ALWAYS);
        mobileDockButtons.put(section, btn);
        mobileDock.getChildren().add(btn);
    }
}
