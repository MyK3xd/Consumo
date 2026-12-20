package com.consumo.ui.views;

import com.consumo.navigation.NavDestination;
import com.consumo.service.AppSettingsService;
import com.consumo.service.ElectricityBillingService;
import com.consumo.service.ElectricityRateService;
import com.consumo.service.WaterBillingService;
import com.consumo.service.WaterRateService;
import com.consumo.theme.ThemeManager;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.Objects;

/**
 * Bill Generation page hosting Water Billing and Electricity Billing alongside
 * Room Billing (coming soon placeholder).
 */
public final class BillGenerationView extends VBox {

    private final WaterBillingPane waterBillingPane;
    private final ElectricityBillingPane electricityBillingPane;
    private final StackPane tabContentHost = new StackPane();

    public BillGenerationView(
            WaterRateService waterRateService,
            WaterBillingService waterBillingService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        this(waterRateService, waterBillingService, null, null, appSettingsService, themeManager);
    }

    public BillGenerationView(
            WaterRateService waterRateService,
            WaterBillingService waterBillingService,
            ElectricityRateService electricityRateService,
            ElectricityBillingService electricityBillingService,
            AppSettingsService appSettingsService,
            ThemeManager themeManager
    ) {
        Objects.requireNonNull(waterRateService, "WaterRateService must not be null.");
        Objects.requireNonNull(waterBillingService, "WaterBillingService must not be null.");
        Objects.requireNonNull(appSettingsService, "AppSettingsService must not be null.");
        Objects.requireNonNull(themeManager, "ThemeManager must not be null.");

        getStyleClass().add("page-container");
        setFillWidth(true);

        VBox header = buildHeader();
        this.waterBillingPane = new WaterBillingPane(
                waterRateService,
                waterBillingService,
                appSettingsService,
                themeManager
        );
        this.electricityBillingPane = (electricityRateService != null && electricityBillingService != null)
                ? new ElectricityBillingPane(
                        electricityRateService,
                        electricityBillingService,
                        appSettingsService,
                        themeManager
                )
                : null;

        Node electricityNode = this.electricityBillingPane != null
                ? this.electricityBillingPane
                : buildSubPlaceholder(
                        "Electricity Billing",
                        "Electricity billing service is not configured."
                );
        Node roomPlaceholder = buildSubPlaceholder(
                "Room Billing",
                "Fixed monthly room billing will be implemented in a later phase."
        );

        ToggleGroup tabs = new ToggleGroup();
        ToggleButton waterTab = new ToggleButton("Water Billing");
        ToggleButton electricityTab = new ToggleButton("Electricity Billing");
        ToggleButton roomTab = new ToggleButton("Room Billing");

        waterTab.setToggleGroup(tabs);
        electricityTab.setToggleGroup(tabs);
        roomTab.setToggleGroup(tabs);
        waterTab.setSelected(true);

        waterTab.getStyleClass().addAll("filter-toggle", "filter-toggle-left");
        electricityTab.getStyleClass().add("filter-toggle");
        roomTab.getStyleClass().addAll("filter-toggle", "filter-toggle-right");

        tabs.selectedToggleProperty().addListener((obs, oldToggle, newToggle) -> {
            if (newToggle == null) {
                oldToggle.setSelected(true);
                return;
            }
            if (newToggle == waterTab) {
                tabContentHost.getChildren().setAll(waterBillingPane);
                waterBillingPane.refresh();
            } else if (newToggle == electricityTab) {
                tabContentHost.getChildren().setAll(electricityNode);
                if (electricityBillingPane != null) {
                    electricityBillingPane.refresh();
                }
            } else {
                tabContentHost.getChildren().setAll(roomPlaceholder);
            }
        });

        HBox tabBar = new HBox(waterTab, electricityTab, roomTab);
        tabBar.setAlignment(Pos.CENTER_LEFT);

        tabContentHost.getChildren().setAll(waterBillingPane);
        VBox.setVgrow(tabContentHost, Priority.ALWAYS);

        getChildren().addAll(header, tabBar, tabContentHost);
    }

    public void refresh() {
        waterBillingPane.refresh();
        if (electricityBillingPane != null) {
            electricityBillingPane.refresh();
        }
    }

    private VBox buildHeader() {
        Label title = new Label(NavDestination.BILL_GENERATION.getLabel());
        title.getStyleClass().add("page-title");

        Label subtitle = new Label(NavDestination.BILL_GENERATION.getSubtitle());
        subtitle.getStyleClass().add("page-subtitle");

        VBox header = new VBox(title, subtitle);
        header.getStyleClass().add("page-header");
        return header;
    }

    private Node buildSubPlaceholder(String titleText, String descriptionText) {
        Label statusPill = new Label("COMING SOON");
        statusPill.getStyleClass().add("placeholder-status-pill");

        Label heading = new Label(titleText);
        heading.getStyleClass().add("placeholder-heading");

        Label description = new Label(descriptionText);
        description.getStyleClass().add("placeholder-description");
        description.setWrapText(true);

        VBox panel = new VBox(statusPill, heading, description);
        panel.getStyleClass().add("placeholder-panel");

        StackPane center = new StackPane(panel);
        center.setAlignment(Pos.CENTER);
        return center;
    }
}
