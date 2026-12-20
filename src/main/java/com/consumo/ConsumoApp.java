package com.consumo;

import com.consumo.navigation.NavDestination;
import com.consumo.navigation.NavigationController;
import com.consumo.storage.StorageException;
import com.consumo.theme.ThemeManager;
import com.consumo.ui.MainLayout;
import com.consumo.ui.views.BillGenerationView;
import com.consumo.ui.views.BillingHistoryView;
import com.consumo.ui.views.ConsumersView;
import com.consumo.ui.views.OverviewView;
import com.consumo.ui.views.PaymentsView;
import com.consumo.ui.views.SettingsView;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;

/**
 * Main JavaFX application entry point for Consumo.
 */
public final class ConsumoApp extends Application {

    private static final double INITIAL_WIDTH = 1120.0;
    private static final double INITIAL_HEIGHT = 720.0;
    private static final double MIN_WIDTH = 820.0;
    private static final double MIN_HEIGHT = 560.0;

    @Override
    public void start(Stage primaryStage) {
        AppContext appContext;
        try {
            appContext = AppContext.initializeDefault();
        } catch (StorageException ex) {
            Alert alert = new Alert(Alert.AlertType.ERROR);
            alert.setTitle("Consumo — Storage Error");
            alert.setHeaderText("Unable to initialize local data storage");
            alert.setContentText(ex.getMessage());
            alert.showAndWait();
            return;
        }

        ThemeManager themeManager = new ThemeManager(appContext.getPreferencesStore());
        NavigationController navigationController = createNavigationController(themeManager, appContext);

        MainLayout root = new MainLayout(navigationController);
        navigationController.navigateTo(NavDestination.OVERVIEW);

        Scene scene = new Scene(root, INITIAL_WIDTH, INITIAL_HEIGHT);
        themeManager.attachScene(scene);

        // Allow toggling borderless fullscreen anytime with F11
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F11) {
                primaryStage.setFullScreen(!primaryStage.isFullScreen());
                event.consume();
            }
        });

        primaryStage.setTitle("Consumo");
        primaryStage.setMinWidth(MIN_WIDTH);
        primaryStage.setMinHeight(MIN_HEIGHT);
        primaryStage.setFullScreenExitHint("Press F11 or Esc to exit borderless full screen");
        primaryStage.setScene(scene);
        primaryStage.setMaximized(true);
        primaryStage.show();
    }

    private NavigationController createNavigationController(ThemeManager themeManager, AppContext appContext) {
        NavigationController controller = new NavigationController();
        controller.registerView(NavDestination.OVERVIEW, OverviewView::new);
        controller.registerView(NavDestination.CONSUMERS, () -> {
            ConsumersView view = new ConsumersView(
                    appContext.getConsumerService(),
                    appContext.getUtilityAssignmentService(),
                    themeManager
            );
            controller.currentDestinationProperty().addListener((obs, oldDest, newDest) -> {
                if (newDest == NavDestination.CONSUMERS) {
                    view.refresh();
                }
            });
            return view;
        });
        controller.registerView(NavDestination.BILL_GENERATION, () -> {
            BillGenerationView view = new BillGenerationView(
                    appContext.getWaterRateService(),
                    appContext.getWaterBillingService(),
                    appContext.getElectricityRateService(),
                    appContext.getElectricityBillingService(),
                    appContext.getAppSettingsService(),
                    themeManager
            );
            controller.currentDestinationProperty().addListener((obs, oldDest, newDest) -> {
                if (newDest == NavDestination.BILL_GENERATION) {
                    view.refresh();
                }
            });
            return view;
        });
        controller.registerView(NavDestination.PAYMENTS, PaymentsView::new);
        controller.registerView(NavDestination.BILLING_HISTORY, () -> {
            BillingHistoryView view = new BillingHistoryView(
                    appContext.getWaterBillingService(),
                    appContext.getElectricityBillingService(),
                    appContext.getStatementPdfExportService(),
                    appContext.getAppSettingsService(),
                    themeManager
            );
            controller.currentDestinationProperty().addListener((obs, oldDest, newDest) -> {
                if (newDest == NavDestination.BILLING_HISTORY) {
                    view.refresh();
                }
            });
            return view;
        });
        controller.registerView(NavDestination.SETTINGS, () -> {
            SettingsView view = new SettingsView(
                    themeManager,
                    appContext.getStorageConfig(),
                    appContext.getBackupService(),
                    appContext.getAppSettingsService(),
                    appContext.getStatementPdfExportService()
            );
            controller.currentDestinationProperty().addListener((obs, oldDest, newDest) -> {
                if (newDest == NavDestination.SETTINGS) {
                    view.refresh();
                }
            });
            return view;
        });
        return controller;
    }

    public static void main(String[] args) {
        launch(args);
    }
}
