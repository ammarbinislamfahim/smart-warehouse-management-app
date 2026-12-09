package view;

import java.util.Optional;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.Modality;
import javafx.stage.Stage;
import model.AuthService;

/**
 * The sign-in window the desktop software opens before anything else.
 *
 * Accounts come from the shared users table, so the same username and password
 * work here, on the website and in the mobile app. Point this copy of the app
 * at the central database (DB_URL) and the central server decides who gets in.
 */
public final class LoginWindow {
    private final AuthService auth;

    private final TextField usernameField = new TextField();
    private final PasswordField passwordField = new PasswordField();
    private final Label errorLabel = new Label();

    private AuthService.Session result;

    public LoginWindow(AuthService auth) {
        this.auth = auth;
    }

    /** Opens the window and waits. Empty means the person closed it instead. */
    public Optional<AuthService.Session> showAndWait(String databaseLabel) {
        var stage = new Stage();
        stage.setTitle("Sign in · Warehouse Management");
        stage.initModality(Modality.APPLICATION_MODAL);

        var heading = new Label("Warehouse Management");
        heading.getStyleClass().add("page-title");
        var sub = new Label("Sign in with your warehouse account");
        sub.getStyleClass().add("page-subtitle");

        usernameField.setPromptText("username");
        passwordField.setPromptText("password");
        errorLabel.getStyleClass().add("status-error");
        errorLabel.setWrapText(true);
        errorLabel.setManaged(false);
        errorLabel.setVisible(false);

        var signIn = new Button("Sign in");
        signIn.getStyleClass().add("btn-primary");
        signIn.setMaxWidth(Double.MAX_VALUE);
        signIn.setDefaultButton(true);
        signIn.setOnAction(e -> attempt(stage));

        var dbLabel = new Label("Database: " + databaseLabel);
        dbLabel.getStyleClass().add("status-meta");

        var box = new VBox(10,
                heading, sub,
                UiFormat.fieldLabel("Username"), usernameField,
                UiFormat.fieldLabel("Password"), passwordField,
                errorLabel, signIn, dbLabel);
        box.setPadding(new Insets(26));
        box.setAlignment(Pos.CENTER_LEFT);
        box.setPrefWidth(360);

        var scene = new Scene(box);
        var css = getClass().getResource("/styles.css");
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }
        var icon = getClass().getResourceAsStream("/icon.png");
        if (icon != null) {
            stage.getIcons().add(new Image(icon));
        }
        stage.setScene(scene);
        stage.setResizable(false);
        usernameField.requestFocus();
        stage.showAndWait();

        return Optional.ofNullable(result);
    }

    private void attempt(Stage stage) {
        try {
            result = auth.login(usernameField.getText(), passwordField.getText(), "desktop-app");
            stage.close();
        } catch (IllegalArgumentException refused) {
            showError(refused.getMessage());
        } catch (RuntimeException broken) {
            showError("Cannot reach the user database: " + broken.getMessage());
        }
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setManaged(true);
        errorLabel.setVisible(true);
        passwordField.clear();
        passwordField.requestFocus();
    }
}
