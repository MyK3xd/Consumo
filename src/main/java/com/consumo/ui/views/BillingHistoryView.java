package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.ui.components.UnderConstructionView;
import javafx.scene.layout.StackPane;

/**
 * Billing History page placeholder.
 */
public final class BillingHistoryView extends StackPane {

    public BillingHistoryView() {
        UnderConstructionView placeholder = new UnderConstructionView(
                NavDestination.BILLING_HISTORY,
                "Completed billing cycles, historical water consumption records, and past "
                        + "household statements will be accessible here once implemented."
        );
        getChildren().add(placeholder);
    }
}
