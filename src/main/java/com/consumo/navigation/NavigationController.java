package com.consumo.navigation;

import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.scene.Node;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Coordinates navigation between top-level application pages.
 * Lazily instantiates and caches views by {@link NavDestination}.
 */
public final class NavigationController {

    private final Map<NavDestination, Supplier<Node>> viewFactories = new EnumMap<>(NavDestination.class);
    private final Map<NavDestination, Node> viewCache = new EnumMap<>(NavDestination.class);

    private final ObjectProperty<NavDestination> currentDestination = new SimpleObjectProperty<>();
    private final ObjectProperty<Node> currentView = new SimpleObjectProperty<>();

    public void registerView(NavDestination destination, Supplier<Node> factory) {
        Objects.requireNonNull(destination, "destination must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        viewFactories.put(destination, factory);
    }

    public void navigateTo(NavDestination destination) {
        Objects.requireNonNull(destination, "destination must not be null");
        Supplier<Node> factory = viewFactories.get(destination);
        if (factory == null) {
            throw new IllegalStateException("No view registered for destination: " + destination);
        }
        Node view = viewCache.computeIfAbsent(destination, key -> factory.get());
        currentDestination.set(destination);
        currentView.set(view);
    }

    public NavDestination getCurrentDestination() {
        return currentDestination.get();
    }

    public ReadOnlyObjectProperty<NavDestination> currentDestinationProperty() {
        return currentDestination;
    }

    public Node getCurrentView() {
        return currentView.get();
    }

    public ReadOnlyObjectProperty<Node> currentViewProperty() {
        return currentView;
    }
}
