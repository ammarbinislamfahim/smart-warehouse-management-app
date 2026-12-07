package view;

import javafx.scene.layout.Region;
import javafx.scene.shape.SVGPath;

/**
 * Uniform 16x16 SVG line icons (Lucide geometry) scaled consistently across the app shell.
 */
public final class Icons {
    private Icons() {
    }

    public static Region warehouseBrand() {
        return icon("M3 21V9l9-6 9 6v12h-5v-7H8v7H3zm7-7h4v7h-4v-7z", "icon-brand", 18);
    }

    public static Region overview() {
        return icon("M3 3h7v9H3V3zm11 0h7v5h-7V3zm0 9h7v9h-7v-9zM3 16h7v5H3v-5z", "nav-icon", 16);
    }

    public static Region inventory() {
        return icon("M12 2L3 7v10l9 5 9-5V7l-9-5zm0 2.2l6.8 3.8L12 11.8 5.2 8 12 4.2zM5 9.7l6 3.3v6.8l-6-3.3V9.7zm8 10.1V13l6-3.3v6.8l-6 3.3z", "nav-icon", 16);
    }

    public static Region orders() {
        return icon("M9 5H7a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h10a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2M9 5a2 2 0 0 1 2-2h2a2 2 0 0 1 2 2M9 5h6M9 12h6M9 16h4", "nav-icon", 16);
    }

    public static Region ledger() {
        return icon("M5 3h2v11h2.5L6 18l-3.5-4H5V3zm12 18h-2V10h-2.5L16 6l3.5 4H17v11z", "nav-icon", 16);
    }

    public static Region suppliers() {
        return icon("M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2M9 7a4 4 0 1 0 0-8 4 4 0 0 0 0 8zm14 14v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75", "nav-icon", 16);
    }

    public static Region warehouses() {
        return icon("M3 21h18M5 21V7l7-4 7 4v14M9 21v-6h6v6M9 9h.01M15 9h.01M9 13h.01M15 13h.01", "nav-icon", 16);
    }

    public static Region intelligence() {
        return icon("M12 2a10 10 0 1 0 10 10A10 10 0 0 0 12 2zm3.9 6.1l-2.3 5.5-5.5 2.3 2.3-5.5 5.5-2.3z", "nav-icon", 16);
    }

    public static Region digitalTwin() {
        return icon("M12 2l9 5v10l-9 5-9-5V7l9-5zm0 2.3L5.2 8 12 11.7 18.8 8 12 4.3zM5 9.8v5.9l6 3.3v-5.9L5 9.8zm8 9.2l6-3.3V9.8l-6 3.3v5.9z", "nav-icon", 16);
    }

    public static Region forecast() {
        return icon("M3 3v18h18M7 14l4-4 4 3 5-6", "nav-icon", 16);
    }

    public static Region securityApi() {
        return icon("M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10zm-2-9l2 2 4-4", "nav-icon", 16);
    }

    public static Region menu() {
        return icon("M3 5h18v2H3V5zm0 6h18v2H3v-2zm0 6h18v2H3v-2z", "nav-icon", 16);
    }

    private static Region icon(String svgPathData, String styleClass, double size) {
        var shape = new SVGPath();
        shape.setContent(svgPathData);

        var region = new Region();
        region.setShape(shape);
        region.setMinSize(size, size);
        region.setPrefSize(size, size);
        region.setMaxSize(size, size);
        region.getStyleClass().add(styleClass);
        return region;
    }
}
