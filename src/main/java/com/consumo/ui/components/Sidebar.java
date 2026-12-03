package com.consumo.ui.components;

import com.consumo.navigation.NavDestination;
import com.consumo.navigation.NavigationController;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent left navigation sidebar with manual expand/collapse and
 * restrained hover-overlay expansion when collapsed.
 */
public final class Sidebar extends VBox {

    public static final double COLLAPSED_WIDTH = 64.0;
    public static final double EXPANDED_WIDTH = 228.0;
    private static final double MAX_HOVER_WIDTH_RATIO = 0.30;
    private static final Duration TRANSITION_DURATION = Duration.millis(160);

    private final NavigationController navigationController;
    private final Map<NavDestination, Button> navButtons = new EnumMap<>(NavDestination.class);
    private final List<Node> collapsibleLabels = new ArrayList<>();

    private final DoubleProperty currentWidth = new SimpleDoubleProperty(EXPANDED_WIDTH);
    private final DoubleProperty pinnedWidth = new SimpleDoubleProperty(EXPANDED_WIDTH);

    private boolean manuallyExpanded = true;
    private boolean hoverExpanded = false;
    private boolean suppressHoverUntilExit = false;
    private double hostAvailableWidth = 1080.0;

    private Timeline widthTimeline;
    private Timeline pinnedWidthTimeline;

    private Button toggleButton;
    private StackPane toggleIconHolder;
    private Label toggleLabel;

    public Sidebar(NavigationController navigationController) {
        this.navigationController = navigationController;
        getStyleClass().add("sidebar");
        setFillWidth(true);
        setMaxHeight(Double.MAX_VALUE);

        bindWidthDimensions();
        installClip();

        getChildren().addAll(buildHeader(), buildNavList(), buildSpacer(), buildFooter());

        navigationController.currentDestinationProperty().addListener((obs, oldVal, newVal) -> {
            updateSelectedState(newVal);
        });
        updateSelectedState(navigationController.getCurrentDestination());

        installHoverHandlers();
        applyLabelVisibility(true);
    }

    /**
     * Informs the sidebar of the current application window width so hover expansion
     * never exceeds approximately 30% of the available width.
     */
    public void setHostAvailableWidth(double width) {
        if (width <= 0) {
            return;
        }
        this.hostAvailableWidth = width;
        if (hoverExpanded && !manuallyExpanded) {
            double cappedWidth = computeHoverExpandedWidth();
            stopTimeline(widthTimeline);
            currentWidth.set(cappedWidth);
        }
    }

    /**
     * Width reserved in the base layout so main content stays stable during hover expansion
     * and only adjusts when the user manually expands or collapses the sidebar.
     */
    public ReadOnlyDoubleProperty pinnedWidthProperty() {
        return pinnedWidth;
    }

    public boolean isManuallyExpanded() {
        return manuallyExpanded;
    }

    public void toggleManualExpansion() {
        manuallyExpanded = !manuallyExpanded;
        if (manuallyExpanded) {
            hoverExpanded = false;
            suppressHoverUntilExit = false;
            getStyleClass().remove("sidebar-hover-expanded");
            applyLabelVisibility(true);
            updateToggleButtonAppearance(true);
            animateCurrentWidth(EXPANDED_WIDTH);
            animatePinnedWidth(EXPANDED_WIDTH);
        } else {
            hoverExpanded = false;
            suppressHoverUntilExit = true;
            getStyleClass().remove("sidebar-hover-expanded");
            applyLabelVisibility(false);
            updateToggleButtonAppearance(false);
            animateCurrentWidth(COLLAPSED_WIDTH);
            animatePinnedWidth(COLLAPSED_WIDTH);
        }
    }

    private void bindWidthDimensions() {
        minWidthProperty().bind(currentWidth);
        prefWidthProperty().bind(currentWidth);
        maxWidthProperty().bind(currentWidth);
    }

    private void installClip() {
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
    }

    private Node buildHeader() {
        StackPane brandMark = new StackPane(NavIcons.brandMark(18, "sidebar-brand-icon"));
        brandMark.getStyleClass().add("sidebar-brand-mark");

        Label title = new Label("Consumo");
        title.getStyleClass().add("sidebar-brand-title");

        Label subtitle = new Label("Utility Billing");
        subtitle.getStyleClass().add("sidebar-brand-subtitle");

        VBox brandText = new VBox(1, title, subtitle);
        brandText.setAlignment(Pos.CENTER_LEFT);
        collapsibleLabels.add(brandText);

        HBox header = new HBox(12, brandMark, brandText);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("sidebar-header");
        return header;
    }

    private Node buildNavList() {
        VBox navList = new VBox();
        navList.getStyleClass().add("sidebar-nav-list");

        for (NavDestination destination : NavDestination.values()) {
            Button itemButton = createNavButton(destination);
            navButtons.put(destination, itemButton);
            navList.getChildren().add(itemButton);
        }
        return navList;
    }

    private Button createNavButton(NavDestination destination) {
        Region indicator = new Region();
        indicator.getStyleClass().add("nav-item-indicator");

        Node icon = NavIcons.forDestination(destination, 18, "nav-item-icon");
        StackPane iconSlot = new StackPane(icon);
        iconSlot.setMinWidth(28);
        iconSlot.setPrefWidth(28);
        iconSlot.setMaxWidth(28);
        iconSlot.setAlignment(Pos.CENTER);

        Label label = new Label(destination.getLabel());
        label.getStyleClass().add("nav-item-label");
        label.setMinWidth(Region.USE_PREF_SIZE);
        collapsibleLabels.add(label);

        HBox row = new HBox(10, indicator, iconSlot, label);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(0, 10, 0, 5));

        Button button = new Button();
        button.setGraphic(row);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("nav-item");
        button.setFocusTraversable(true);
        button.setOnAction(event -> navigationController.navigateTo(destination));

        return button;
    }

    private Node buildSpacer() {
        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    private Node buildFooter() {
        toggleIconHolder = new StackPane(NavIcons.sidebarToggle(true, 18, "sidebar-toggle-icon"));
        toggleIconHolder.setMinWidth(28);
        toggleIconHolder.setPrefWidth(28);
        toggleIconHolder.setMaxWidth(28);
        toggleIconHolder.setAlignment(Pos.CENTER);

        toggleLabel = new Label("Collapse");
        toggleLabel.getStyleClass().add("nav-item-label");
        toggleLabel.setMinWidth(Region.USE_PREF_SIZE);
        collapsibleLabels.add(toggleLabel);

        HBox toggleContent = new HBox(10, toggleIconHolder, toggleLabel);
        toggleContent.setAlignment(Pos.CENTER_LEFT);

        toggleButton = new Button();
        toggleButton.setGraphic(toggleContent);
        toggleButton.setMaxWidth(Double.MAX_VALUE);
        toggleButton.getStyleClass().add("sidebar-toggle-button");
        toggleButton.setTooltip(new Tooltip("Collapse sidebar"));
        toggleButton.setOnAction(event -> toggleManualExpansion());

        VBox footer = new VBox(toggleButton);
        footer.getStyleClass().add("sidebar-footer");
        return footer;
    }

    private void installHoverHandlers() {
        addEventHandler(MouseEvent.MOUSE_ENTERED, event -> {
            if (!manuallyExpanded && !suppressHoverUntilExit && !hoverExpanded) {
                enterHoverExpansion();
            }
        });

        addEventHandler(MouseEvent.MOUSE_EXITED, event -> {
            suppressHoverUntilExit = false;
            if (!manuallyExpanded && hoverExpanded) {
                exitHoverExpansion();
            }
        });
    }

    private void enterHoverExpansion() {
        hoverExpanded = true;
        if (!getStyleClass().contains("sidebar-hover-expanded")) {
            getStyleClass().add("sidebar-hover-expanded");
        }
        applyLabelVisibility(true);
        animateCurrentWidth(computeHoverExpandedWidth());
    }

    private void exitHoverExpansion() {
        hoverExpanded = false;
        getStyleClass().remove("sidebar-hover-expanded");
        applyLabelVisibility(false);
        animateCurrentWidth(COLLAPSED_WIDTH);
    }

    private double computeHoverExpandedWidth() {
        double maxAllowed = hostAvailableWidth * MAX_HOVER_WIDTH_RATIO;
        return Math.max(COLLAPSED_WIDTH, Math.min(EXPANDED_WIDTH, maxAllowed));
    }

    private void applyLabelVisibility(boolean visible) {
        for (Node labelNode : collapsibleLabels) {
            labelNode.setVisible(visible);
            labelNode.setManaged(visible);
        }
    }

    private void updateToggleButtonAppearance(boolean expanded) {
        toggleIconHolder.getChildren().setAll(NavIcons.sidebarToggle(expanded, 18, "sidebar-toggle-icon"));
        toggleLabel.setText(expanded ? "Collapse" : "Pin Open");
        toggleButton.setTooltip(new Tooltip(expanded ? "Collapse sidebar" : "Expand sidebar"));
    }

    private void updateSelectedState(NavDestination selected) {
        for (Map.Entry<NavDestination, Button> entry : navButtons.entrySet()) {
            Button button = entry.getValue();
            if (entry.getKey() == selected) {
                if (!button.getStyleClass().contains("nav-item-active")) {
                    button.getStyleClass().add("nav-item-active");
                }
            } else {
                button.getStyleClass().remove("nav-item-active");
            }
        }
    }

    private void animateCurrentWidth(double targetWidth) {
        stopTimeline(widthTimeline);
        widthTimeline = new Timeline(new KeyFrame(
                TRANSITION_DURATION,
                new KeyValue(currentWidth, targetWidth, Interpolator.EASE_BOTH)
        ));
        widthTimeline.play();
    }

    private void animatePinnedWidth(double targetWidth) {
        stopTimeline(pinnedWidthTimeline);
        pinnedWidthTimeline = new Timeline(new KeyFrame(
                TRANSITION_DURATION,
                new KeyValue(pinnedWidth, targetWidth, Interpolator.EASE_BOTH)
        ));
        pinnedWidthTimeline.play();
    }

    private void stopTimeline(Timeline timeline) {
        if (timeline != null) {
            timeline.stop();
        }
    }
}
