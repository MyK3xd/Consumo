package com.consumo.ui.components;

import com.consumo.navigation.NavDestination;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Reusable placeholder component for pages whose business functionality
 * will be implemented in later development phases.
 */
public final class UnderConstructionView extends ScrollPane {

    public UnderConstructionView(NavDestination destination, String friendlyDescription) {
        getStyleClass().add("page-scroll");
        setFitToWidth(true);
        setFitToHeight(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);

        VBox header = buildHeader(destination.getLabel(), destination.getSubtitle());
        VBox placeholderCard = buildPlaceholderCard(destination, friendlyDescription);

        StackPane cardHost = new StackPane(placeholderCard);
        cardHost.setAlignment(Pos.CENTER);
        VBox.setVgrow(cardHost, Priority.ALWAYS);

        VBox pageContainer = new VBox(header, cardHost);
        pageContainer.getStyleClass().add("page-container");
        pageContainer.setFillWidth(true);

        setContent(pageContainer);
    }

    private VBox buildHeader(String titleText, String subtitleText) {
        Label title = new Label(titleText);
        title.getStyleClass().add("page-title");

        Label subtitle = new Label(subtitleText);
        subtitle.getStyleClass().add("page-subtitle");

        VBox header = new VBox(title, subtitle);
        header.getStyleClass().add("page-header");
        return header;
    }

    private VBox buildPlaceholderCard(NavDestination destination, String friendlyDescription) {
        Node icon = NavIcons.forDestination(destination, 26, "placeholder-icon");
        StackPane iconBadge = new StackPane(icon);
        iconBadge.getStyleClass().add("placeholder-icon-badge");

        Label statusPill = new Label("COMING SOON");
        statusPill.getStyleClass().add("placeholder-status-pill");

        Label heading = new Label("Under Construction");
        heading.getStyleClass().add("placeholder-heading");

        Label description = new Label(friendlyDescription);
        description.getStyleClass().add("placeholder-description");
        description.setWrapText(true);
        description.setMaxWidth(440);

        VBox panel = new VBox(iconBadge, statusPill, heading, description);
        panel.getStyleClass().add("placeholder-panel");
        return panel;
    }
}
