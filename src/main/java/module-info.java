module com.consumo {
    requires java.desktop;
    requires transitive javafx.controls;

    exports com.consumo;
    exports com.consumo.backup;
    exports com.consumo.model;
    exports com.consumo.navigation;
    exports com.consumo.pdf;
    exports com.consumo.repository;
    exports com.consumo.service;
    exports com.consumo.storage;
    exports com.consumo.theme;
    exports com.consumo.ui;
    exports com.consumo.ui.components;
    exports com.consumo.ui.views;
}
