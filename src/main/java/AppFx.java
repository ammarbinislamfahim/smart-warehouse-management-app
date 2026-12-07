import controller.AppFxController;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.stage.Stage;
import view.AppShellView;

/**
 * JavaFX Desktop entry point for the Warehouse Management System.
 */
public class AppFx extends Application {
    private AppFxController controller;

    @Override
    public void start(Stage stage) {
        var shell = new AppShellView();
        this.controller = new AppFxController(shell);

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

    @Override
    public void stop() {
        if (controller != null) {
            controller.shutdown();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
