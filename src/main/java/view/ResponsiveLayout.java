package view;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Responsive layout containers adapting automatically across Phone (<680px),
 * Tablet (680-1023px), and Desktop/Ultrawide (>=1024px) aspect ratios.
 */
public final class ResponsiveLayout {
    public enum Breakpoint {
        PHONE,
        TABLET,
        DESKTOP;

        public static Breakpoint fromWidth(double width) {
            if (width > 0 && width < 680) {
                return PHONE;
            }
            if (width > 0 && width < 1024) {
                return TABLET;
            }
            return DESKTOP;
        }
    }

    private ResponsiveLayout() {
    }

    public static FlowPane responsiveToolbar(Node... items) {
        var flow = new FlowPane(8, 8);
        flow.setAlignment(Pos.CENTER_LEFT);
        flow.getChildren().addAll(items);
        return flow;
    }

    /**
     * Two-region workspace that renders side-by-side on desktop (>=980px)
     * and stacks cleanly inside a vertical ScrollPane on tablets and phones.
     */
    public static class ResponsiveSplitPane extends StackPane {
        private final Region primary;
        private final Region side;
        private final double sideDesktopWidth;

        private final HBox desktopBox = new HBox(16);
        private final ScrollPane compactScroll = new ScrollPane();
        private final VBox compactBox = new VBox(14);
        private boolean currentlyCompact = false;

        public ResponsiveSplitPane(Region primary, Region side, double sideDesktopWidth) {
            this.primary = primary;
            this.side = side;
            this.sideDesktopWidth = sideDesktopWidth;
            setMinWidth(0);

            compactScroll.setContent(compactBox);
            compactScroll.setFitToWidth(true);
            compactScroll.setMinWidth(0);
            compactScroll.getStyleClass().add("overview-scroll");
            primary.setMinWidth(0);
            desktopBox.setMinWidth(0);

            applyDesktop();
            widthProperty().addListener((obs, oldW, newW) -> updateMode(newW.doubleValue()));
        }

        private void updateMode(double width) {
            if (width <= 0) {
                return;
            }
            boolean wantCompact = width < 960;
            if (wantCompact != currentlyCompact) {
                currentlyCompact = wantCompact;
                if (wantCompact) {
                    applyCompact();
                } else {
                    applyDesktop();
                }
            }
            double pad = width < 680 ? 12 : 20;
            if (currentlyCompact) {
                compactBox.setPadding(new Insets(pad));
            } else {
                desktopBox.setPadding(new Insets(pad, 24, pad, 24));
            }
        }

        private void applyDesktop() {
            compactBox.getChildren().clear();
            desktopBox.getChildren().setAll(primary, side);
            desktopBox.setPadding(new Insets(20, 24, 20, 24));

            HBox.setHgrow(primary, Priority.ALWAYS);
            primary.setMinHeight(Region.USE_COMPUTED_SIZE);
            side.setPrefWidth(sideDesktopWidth);
            side.setMinWidth(sideDesktopWidth);
            side.setMaxWidth(sideDesktopWidth);

            getChildren().setAll(desktopBox);
        }

        private void applyCompact() {
            desktopBox.getChildren().clear();
            compactBox.getChildren().setAll(primary, side);
            compactBox.setPadding(new Insets(12));

            primary.setMinHeight(340);
            side.setMinWidth(0);
            side.setPrefWidth(Region.USE_COMPUTED_SIZE);
            side.setMaxWidth(Double.MAX_VALUE);

            getChildren().setAll(compactScroll);
        }
    }
}
