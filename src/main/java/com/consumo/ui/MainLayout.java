package com.consumo.ui;

import com.consumo.navigation.NavigationController;
import com.consumo.ui.components.Sidebar;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;

/**
 * Common application shell shared across all six navigation pages.
 * <p>
 * Uses a two-layer {@link StackPane}: the base layer reserves the sidebar's
 * manually selected (pinned) width next to the main content host, while the
 * sidebar sits in the overlay layer aligned to the left. This allows temporary
 * hover expansion to overlay the content area without resizing or shifting it.
 */
public final class MainLayout extends StackPane {

    private final Sidebar sidebar;
    private final StackPane contentHost;

    public MainLayout(NavigationController navigationController) {
        getStyleClass().add("app-shell");

        this.sidebar = new Sidebar(navigationController);
        this.contentHost = new StackPane();
        this.contentHost.getStyleClass().add("content-host");
        HBox.setHgrow(contentHost, Priority.ALWAYS);

        Region sidebarSpacer = new Region();
        sidebarSpacer.minWidthProperty().bind(sidebar.pinnedWidthProperty());
        sidebarSpacer.prefWidthProperty().bind(sidebar.pinnedWidthProperty());
        sidebarSpacer.maxWidthProperty().bind(sidebar.pinnedWidthProperty());

        HBox baseLayer = new HBox(sidebarSpacer, contentHost);
        baseLayer.setFillHeight(true);

        StackPane.setAlignment(sidebar, Pos.CENTER_LEFT);
        getChildren().addAll(baseLayer, sidebar);

        widthProperty().addListener((obs, oldWidth, newWidth) -> {
            sidebar.setHostAvailableWidth(newWidth.doubleValue());
        });

        navigationController.currentViewProperty().addListener((obs, oldView, newView) -> {
            setContent(newView);
        });
        setContent(navigationController.getCurrentView());
    }

    private void setContent(Node view) {
        if (view != null) {
            contentHost.getChildren().setAll(view);
        } else {
            contentHost.getChildren().clear();
        }
    }
}
