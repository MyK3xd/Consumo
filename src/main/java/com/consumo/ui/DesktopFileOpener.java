package com.consumo.ui;

import javafx.application.Platform;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Opens exported PDF files and folders using the operating system's default handler
 * on a background daemon thread so the JavaFX UI thread never blocks.
 */
public final class DesktopFileOpener {

    private DesktopFileOpener() {
    }

    /**
     * Opens an existing file with the system's default viewer (e.g., default PDF viewer).
     */
    public static void openFile(Path file, Consumer<String> onError) {
        if (file == null || !Files.exists(file)) {
            reportError(onError, "File no longer exists: " + file);
            return;
        }
        launchAsync(file, false, onError);
    }

    /**
     * Opens an existing directory in the native file manager (e.g., Windows File Explorer).
     */
    public static void openDirectory(Path directory, Consumer<String> onError) {
        if (directory == null || !Files.exists(directory) || !Files.isDirectory(directory)) {
            reportError(onError, "Folder is not available: " + directory);
            return;
        }
        launchAsync(directory, true, onError);
    }

    private static void launchAsync(Path target, boolean isDirectory, Consumer<String> onError) {
        Thread worker = new Thread(() -> {
            try {
                if (Desktop.isDesktopSupported()) {
                    Desktop desktop = Desktop.getDesktop();
                    if (desktop.isSupported(Desktop.Action.OPEN)) {
                        desktop.open(target.toFile());
                        return;
                    }
                }
                if (isWindows()) {
                    new ProcessBuilder("explorer.exe", target.toAbsolutePath().toString()).start();
                    return;
                }
                reportError(
                        onError,
                        "Unable to open " + (isDirectory ? "folder" : "file")
                                + " automatically on this system: " + target
                );
            } catch (IOException | UnsupportedOperationException | SecurityException ex) {
                reportError(
                        onError,
                        "Unable to open " + (isDirectory ? "folder" : "file") + ": " + ex.getMessage()
                );
            }
        }, "consumo-desktop-open");
        worker.setDaemon(true);
        worker.start();
    }

    private static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase(Locale.ROOT).contains("win");
    }

    private static void reportError(Consumer<String> onError, String message) {
        if (onError == null) {
            return;
        }
        if (Platform.isFxApplicationThread()) {
            onError.accept(message);
        } else {
            Platform.runLater(() -> onError.accept(message));
        }
    }
}
