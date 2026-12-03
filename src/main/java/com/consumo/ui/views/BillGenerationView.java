package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.ui.components.UnderConstructionView;
import javafx.scene.layout.StackPane;

/**
 * Bill Generation page placeholder.
 */
public final class BillGenerationView extends StackPane {

    public BillGenerationView() {
        UnderConstructionView placeholder = new UnderConstructionView(
                NavDestination.BILL_GENERATION,
                "Water meter readings, shared household billing calculations, and statement "
                        + "preparation tools will appear here in a future update."
        );
        getChildren().add(placeholder);
    }
}
