package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.ui.components.UnderConstructionView;
import javafx.scene.layout.StackPane;

/**
 * Overview page placeholder.
 */
public final class OverviewView extends StackPane {

    public OverviewView() {
        UnderConstructionView placeholder = new UnderConstructionView(
                NavDestination.OVERVIEW,
                "This page will provide a clear summary of active water billing periods, "
                        + "upcoming due dates, and household consumption once billing features are added."
        );
        getChildren().add(placeholder);
    }
}
