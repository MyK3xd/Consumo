package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.ui.components.UnderConstructionView;
import javafx.scene.layout.StackPane;

/**
 * Payments page placeholder.
 */
public final class PaymentsView extends StackPane {

    public PaymentsView() {
        UnderConstructionView placeholder = new UnderConstructionView(
                NavDestination.PAYMENTS,
                "Recording consumer payments, tracking partial or completed balances, and payment "
                        + "confirmations will be available here in a later phase."
        );
        getChildren().add(placeholder);
    }
}
