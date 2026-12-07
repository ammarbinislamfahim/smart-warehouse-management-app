/**
 * Classpath-friendly desktop launcher for jpackage and shaded/fat-jar execution.
 * Avoids JavaFX module-path launcher check when JavaFX jars are bundled on the classpath.
 */
public final class DesktopLauncher {
    private DesktopLauncher() {
    }

    public static void main(String[] args) {
        AppFx.main(args);
    }
}
