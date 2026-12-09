import controller.AppFxController;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import model.AuthService;
import model.Database;
import model.DesktopSession;
import model.SchemaSeeder;
import view.AppShellView;
import view.LoginWindow;

/**
 * JavaFX Desktop entry point for the Warehouse Management System.
 *
 * Nothing opens until somebody signs in. The accounts live in the database, so
 * a desktop pointed at the central database honours the same user list as the
 * website and the mobile app.
 */
public class AppFx extends Application {
    private AppFxController controller;
    private Database db;
    private AuthService auth;

    @Override
    public void start(Stage stage) {
        this.db = new Database();
        this.auth = new AuthService(db);
        if (!prepareAccounts()) {
            Platform.exit();
            return;
        }
        if (!signIn()) {
            // Closed the sign-in window: there is nothing to show.
            Platform.exit();
            return;
        }

        var shell = new AppShellView();
        this.controller = new AppFxController(shell, db, auth, this::signOut);

        var scene = new Scene(shell.getRoot(), 1380, 860);
        var css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }

        // Global Ctrl+K / Cmd+K Warehouse Copilot shortcut
        scene.getAccelerators().put(
                new KeyCodeCombination(KeyCode.K, KeyCombination.SHORTCUT_DOWN),
                () -> controller.openCopilot()
        );

        var iconStream = getClass().getResourceAsStream("/icon.png");
        if (iconStream != null) {
            stage.getIcons().add(new Image(iconStream));
        }

        stage.setTitle("Warehouse Management System");
        stage.setMinWidth(360);
        stage.setMinHeight(580);
        stage.setScene(scene);
        stage.show();
    }

    /**
     * Builds the user tables if they are missing and makes sure there is an
     * administrator to sign in as. Without this a fresh MariaDB install would
     * have no way in at all.
     */
    private boolean prepareAccounts() {
        try {
            try (var c = db.connect()) {
                SchemaSeeder.ensureAuthTables(c);
            }
            auth.ensureDefaultAdmin();
            return true;
        } catch (Exception e) {
            var alert = new Alert(Alert.AlertType.ERROR,
                    "Cannot open the user database, so nobody can sign in.\n\n" + e.getMessage());
            alert.setHeaderText("Database unavailable");
            alert.showAndWait();
            return false;
        }
    }

    private boolean signIn() {
        var session = new LoginWindow(auth).showAndWait(db.modeLabel());
        session.ifPresent(DesktopSession::set);
        return session.isPresent();
    }

    /** Ends the session and asks who is taking over. Exits if nobody does. */
    private void signOut() {
        auth.logout(DesktopSession.token());
        DesktopSession.clear();
        if (signIn()) {
            controller.onUserChanged();
        } else {
            Platform.exit();
        }
    }

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
        if (auth != null && DesktopSession.isSignedIn()) {
            auth.logout(DesktopSession.token());
            DesktopSession.clear();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
