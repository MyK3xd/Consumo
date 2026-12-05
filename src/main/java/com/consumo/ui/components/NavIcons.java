package com.consumo.ui.components;

import com.consumo.navigation.NavDestination;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.SVGPath;

/**
 * Minimal, consistent 24x24 vector icons built with JavaFX {@link SVGPath}.
 * Colors are controlled through CSS style classes rather than hardcoded paints.
 */
public final class NavIcons {

    private static final double BASE_VIEWBOX = 24.0;

    // Clean 24x24 stroke-based paths (Feather/Lucide geometric style)
    private static final String PATH_DROPLET =
            "M12 2.7 C12 2.7 6 9.2 6 14 a6 6 0 0 0 12 0 C18 9.2 12 2.7 12 2.7 Z";

    private static final String PATH_OVERVIEW =
            "M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z";

    private static final String PATH_CONSUMERS =
            "M16 21 V19 A4 4 0 0 0 12 15 H6 A4 4 0 0 0 2 19 V21 "
                    + "M9 11 A4 4 0 1 0 9 3 A4 4 0 0 0 9 11 Z "
                    + "M22 21 V19 A4 4 0 0 0 19 15.13 "
                    + "M16 3.13 A4 4 0 0 1 16 10.87";

    private static final String PATH_BILL_GENERATION =
            "M6 2 H15 L20 7 V22 H6 Z "
                    + "M14 2 V8 H20 "
                    + "M9 13 H17 M9 17 H14";

    private static final String PATH_PAYMENTS =
            "M2 6 H22 V18 H2 Z M2 10 H22 M6 14 H10";

    private static final String PATH_BILLING_HISTORY =
            "M3 12 A9 9 0 1 0 6 5.3 L3 8 M3 3 V8 H8 M12 7 V12 L15 14";

    private static final String PATH_SETTINGS =
            "M12 15 A3 3 0 1 0 12 9 A3 3 0 0 0 12 15 Z "
                    + "M19.4 15 A1.65 1.65 0 0 0 19.73 16.82 L19.79 16.88 A2 2 0 0 1 16.96 19.71 L16.9 19.65 "
                    + "A1.65 1.65 0 0 0 15.08 19.32 A1.65 1.65 0 0 0 14.08 20.83 V21 A2 2 0 0 1 10.08 21 V20.91 "
                    + "A1.65 1.65 0 0 0 9 19.4 A1.65 1.65 0 0 0 7.18 19.73 L7.12 19.79 A2 2 0 0 1 4.29 16.96 L4.35 16.9 "
                    + "A1.65 1.65 0 0 0 4.68 15.08 A1.65 1.65 0 0 0 3.17 14.08 H3 A2 2 0 0 1 3 10.08 H3.09 "
                    + "A1.65 1.65 0 0 0 4.6 9 A1.65 1.65 0 0 0 4.27 7.18 L4.21 7.12 A2 2 0 0 1 7.04 4.29 L7.1 4.35 "
                    + "A1.65 1.65 0 0 0 8.92 4.68 H9 A1.65 1.65 0 0 0 9.92 3.17 V3 A2 2 0 0 1 13.92 3 V3.09 "
                    + "A1.65 1.65 0 0 0 15 4.6 A1.65 1.65 0 0 0 16.82 4.27 L16.88 4.21 A2 2 0 0 1 19.71 7.04 L19.65 7.1 "
                    + "A1.65 1.65 0 0 0 19.32 8.92 V9 A1.65 1.65 0 0 0 20.83 9.92 H21 A2 2 0 0 1 21 13.92 H20.91 "
                    + "A1.65 1.65 0 0 0 19.4 15 Z";

    private static final String PATH_SIDEBAR_COLLAPSE =
            "M3 4 H21 V20 H3 Z M9 4 V20 M16 15 L13 12 L16 9";

    private static final String PATH_SIDEBAR_EXPAND =
            "M3 4 H21 V20 H3 Z M9 4 V20 M13 9 L16 12 L13 15";

    private NavIcons() {
    }

    public static Node forDestination(NavDestination destination, double size, String styleClass) {
        String path = switch (destination) {
            case OVERVIEW -> PATH_OVERVIEW;
            case CONSUMERS -> PATH_CONSUMERS;
            case BILL_GENERATION -> PATH_BILL_GENERATION;
            case PAYMENTS -> PATH_PAYMENTS;
            case BILLING_HISTORY -> PATH_BILLING_HISTORY;
            case SETTINGS -> PATH_SETTINGS;
        };
        return createIcon(path, size, styleClass);
    }

    public static Node brandMark(double size, String styleClass) {
        return createIcon(PATH_DROPLET, size, styleClass);
    }

    public static Node sidebarToggle(boolean expanded, double size, String styleClass) {
        return createIcon(expanded ? PATH_SIDEBAR_COLLAPSE : PATH_SIDEBAR_EXPAND, size, styleClass);
    }

    private static Node createIcon(String svgPathData, double size, String styleClass) {
        SVGPath svg = new SVGPath();
        svg.setContent(svgPathData);
        svg.getStyleClass().add(styleClass);

        double scale = size / BASE_VIEWBOX;
        svg.setScaleX(scale);
        svg.setScaleY(scale);

        Group scaledGroup = new Group(svg);
        StackPane wrapper = new StackPane(scaledGroup);
        wrapper.setMinSize(size, size);
        wrapper.setPrefSize(size, size);
        wrapper.setMaxSize(size, size);
        wrapper.setMouseTransparent(true);
        return wrapper;
    }
}
