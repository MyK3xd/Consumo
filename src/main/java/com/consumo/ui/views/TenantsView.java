package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.ui.components.UnderConstructionView;
import javafx.scene.layout.StackPane;

/**
 * Tenants page placeholder.
 */
public final class TenantsView extends StackPane {

    public TenantsView() {
        UnderConstructionView placeholder = new UnderConstructionView(
                NavDestination.TENANTS,
                "Tenant directory, room or unit assignments, and sub-meter profiles "
                        + "will be managed here in an upcoming phase."
        );
        getChildren().add(placeholder);
    }
}
