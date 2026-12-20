package com.consumo.service;

import com.consumo.model.ElectricityBillStatus;
import com.consumo.model.ElectricityBillingCycle;
import com.consumo.model.PdfExportResult;
import com.consumo.model.PdfOverwritePolicy;
import com.consumo.model.PrintableBillingPacket;
import com.consumo.model.StatementPdfLayoutMode;
import com.consumo.model.WaterBillStatus;
import com.consumo.model.WaterBillingCycle;
import com.consumo.pdf.StatementPdfRenderer;
import com.consumo.storage.StorageException;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.UUID;

/**
 * Service responsible for exporting finalized household billing statements to print-ready A4 PDF files.
 *
 * <p>Strictly uses finalized billing snapshots as its source of truth, enforces destination
 * availability without silent redirection, prevents accidental overwriting, and writes PDFs atomically.</p>
 */
public final class StatementPdfExportService {

    private final AppSettingsService appSettingsService;
    private final StatementPdfRenderer renderer;

    public StatementPdfExportService(AppSettingsService appSettingsService) {
        this(appSettingsService, new StatementPdfRenderer());
    }

    public StatementPdfExportService(AppSettingsService appSettingsService, StatementPdfRenderer renderer) {
        this.appSettingsService = Objects.requireNonNull(appSettingsService, "AppSettingsService must not be null.");
        this.renderer = Objects.requireNonNull(renderer, "StatementPdfRenderer must not be null.");
    }

    /**
     * Builds a filesystem-safe PDF filename based on the billing period and bill ID.
     */
    public String buildDefaultFilename(String billingPeriodLabel, String billId) {
        String safePeriod = sanitizeFilenamePart(billingPeriodLabel);
        String safeBillId = sanitizeFilenamePart(billId);
        if (safeBillId.isEmpty()) {
            return "Consumo_Statements_" + safePeriod + ".pdf";
        }
        return "Consumo_Statements_" + safePeriod + "_" + safeBillId + ".pdf";
    }

    /**
     * Returns the currently configured PDF destination directory (custom if set, otherwise default).
     */
    public Path getConfiguredDestination() {
        return appSettingsService.getPdfStatementsDirectory();
    }

    /**
     * Returns {@code true} if the currently configured destination is accessible for export.
     * For the default folder, checks whether it exists and is writable or its root can be created;
     * for a custom folder, requires that the folder currently exists and is a writable directory.
     */
    public boolean isConfiguredDestinationAvailable() {
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean isCustom = appSettingsService.isUsingCustomPdfStatementsDirectory();
        return isDirectoryAvailable(dest, !isCustom);
    }

    /**
     * Ensures the configured destination folder is ready to be opened in the OS file explorer.
     * Auto-creates the default folder when needed; throws {@link PdfDestinationUnavailableException}
     * if a custom folder is unavailable or creation fails.
     */
    public Path prepareConfiguredDestinationForOpen() {
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        ensureDestinationReady(dest, allowCreate);
        return dest;
    }

    /**
     * Validates the configured destination and returns the default target PDF file path
     * for {@code cycle} so callers can check whether a file already exists before writing.
     */
    public Path resolveTargetFileInConfiguredDestination(WaterBillingCycle cycle) {
        validateFinalizedCycle(cycle);
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        ensureDestinationReady(dest, allowCreate);
        return dest.resolve(buildDefaultFilename(cycle.billingPeriodLabel(), cycle.billId()));
    }

    /**
     * Validates the configured destination and returns the default target PDF file path
     * for a finalized {@link ElectricityBillingCycle}.
     */
    public Path resolveTargetFileInConfiguredDestination(ElectricityBillingCycle cycle) {
        validateFinalizedElectricityCycle(cycle);
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        ensureDestinationReady(dest, allowCreate);
        return dest.resolve(buildDefaultFilename(cycle.billingPeriodLabel(), cycle.billId()));
    }

    /**
     * Exports a finalized {@link WaterBillingCycle} to the currently configured PDF destination.
     * Never silently redirects to another folder if the configured destination is unavailable.
     */
    public PdfExportResult exportWaterBillingCycle(
            WaterBillingCycle cycle,
            PdfOverwritePolicy overwritePolicy
    ) {
        validateFinalizedCycle(cycle);
        PrintableBillingPacket packet = PrintableBillingPacket.fromWaterBillingCycle(cycle);
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        return exportPacket(packet, dest, allowCreate, overwritePolicy, null);
    }

    /**
     * Exports a finalized {@link ElectricityBillingCycle} to the currently configured PDF destination.
     */
    public PdfExportResult exportElectricityBillingCycle(
            ElectricityBillingCycle cycle,
            PdfOverwritePolicy overwritePolicy
    ) {
        validateFinalizedElectricityCycle(cycle);
        PrintableBillingPacket packet = PrintableBillingPacket.fromElectricityBillingCycle(cycle);
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        return exportPacket(packet, dest, allowCreate, overwritePolicy, null);
    }

    /**
     * Exports a finalized {@link WaterBillingCycle} to an explicit destination directory
     * (for example, after the user selects an alternate folder when the configured one is unavailable).
     */
    public PdfExportResult exportWaterBillingCycleToDirectory(
            WaterBillingCycle cycle,
            Path destinationDirectory,
            boolean allowCreateDirectory,
            PdfOverwritePolicy overwritePolicy
    ) {
        validateFinalizedCycle(cycle);
        PrintableBillingPacket packet = PrintableBillingPacket.fromWaterBillingCycle(cycle);
        return exportPacket(packet, destinationDirectory, allowCreateDirectory, overwritePolicy, null);
    }

    /**
     * Exports a finalized {@link ElectricityBillingCycle} to an explicit destination directory.
     */
    public PdfExportResult exportElectricityBillingCycleToDirectory(
            ElectricityBillingCycle cycle,
            Path destinationDirectory,
            boolean allowCreateDirectory,
            PdfOverwritePolicy overwritePolicy
    ) {
        validateFinalizedElectricityCycle(cycle);
        PrintableBillingPacket packet = PrintableBillingPacket.fromElectricityBillingCycle(cycle);
        return exportPacket(packet, destinationDirectory, allowCreateDirectory, overwritePolicy, null);
    }

    /**
     * Exports combined finalized Water and Electricity billing cycles for the same period
     * to the configured destination without recalculating historical data.
     */
    public PdfExportResult exportCombinedCycles(
            WaterBillingCycle waterCycle,
            ElectricityBillingCycle electricityCycle,
            PdfOverwritePolicy overwritePolicy
    ) {
        if (waterCycle != null) {
            validateFinalizedCycle(waterCycle);
        }
        if (electricityCycle != null) {
            validateFinalizedElectricityCycle(electricityCycle);
        }
        PrintableBillingPacket packet = PrintableBillingPacket.fromCombinedCycles(waterCycle, electricityCycle);
        Path dest = appSettingsService.getPdfStatementsDirectory();
        boolean allowCreate = !appSettingsService.isUsingCustomPdfStatementsDirectory();
        return exportPacket(packet, dest, allowCreate, overwritePolicy, null);
    }

    /**
     * Exports any finalized {@link PrintableBillingPacket} to {@code destinationDirectory}.
     */
    public PdfExportResult exportPacket(
            PrintableBillingPacket packet,
            Path destinationDirectory,
            boolean allowCreateDirectory,
            PdfOverwritePolicy overwritePolicy,
            StatementPdfLayoutMode layoutModeOverride
    ) {
        Objects.requireNonNull(packet, "PrintableBillingPacket must not be null.");
        Objects.requireNonNull(overwritePolicy, "PdfOverwritePolicy must not be null.");
        if (destinationDirectory == null) {
            throw new PdfDestinationUnavailableException(null, "PDF destination folder is not configured.");
        }

        Path normalizedDir = destinationDirectory.toAbsolutePath().normalize();
        ensureDestinationReady(normalizedDir, allowCreateDirectory);

        String baseFileName = buildDefaultFilename(packet.billingPeriodLabel(), packet.billId());
        Path targetFile = resolveOutputPath(normalizedDir, baseFileName, overwritePolicy);

        StatementPdfRenderer.RenderedPdfDocument rendered = renderer.render(packet, layoutModeOverride);
        writePdfAtomically(targetFile, rendered.pdfBytes());

        return new PdfExportResult(
                targetFile,
                rendered.layoutMode(),
                rendered.pageCount(),
                packet.statements().size(),
                rendered.usedDetailedFallback()
        );
    }

    private static void validateFinalizedCycle(WaterBillingCycle cycle) {
        if (cycle == null) {
            throw new ValidationException("Select a finalized billing cycle to export.");
        }
        if (cycle.status() != WaterBillStatus.FINALIZED) {
            throw new ValidationException("Only finalized billing cycles can be exported to PDF.");
        }
        if (cycle.householdStatements().isEmpty()) {
            throw new ValidationException("This billing cycle has no household statements to export.");
        }
    }

    private static void validateFinalizedElectricityCycle(ElectricityBillingCycle cycle) {
        if (cycle == null) {
            throw new ValidationException("Select a finalized electricity billing cycle to export.");
        }
        if (cycle.status() != ElectricityBillStatus.FINALIZED) {
            throw new ValidationException("Only finalized electricity billing cycles can be exported to PDF.");
        }
        if (cycle.householdStatements().isEmpty()) {
            throw new ValidationException("This electricity billing cycle has no household statements to export.");
        }
    }

    private static boolean isDirectoryAvailable(Path dir, boolean allowCreateIfMissing) {
        if (dir == null) {
            return false;
        }
        Path root = dir.getRoot();
        if (root != null && !Files.exists(root)) {
            return false;
        }
        if (Files.exists(dir)) {
            return Files.isDirectory(dir) && Files.isWritable(dir);
        }
        if (!allowCreateIfMissing) {
            return false;
        }
        Path ancestor = dir.getParent();
        while (ancestor != null && !Files.exists(ancestor)) {
            ancestor = ancestor.getParent();
        }
        return ancestor != null && Files.isDirectory(ancestor) && Files.isWritable(ancestor);
    }

    private static void ensureDestinationReady(Path dir, boolean allowCreateIfMissing) {
        Path root = dir.getRoot();
        if (root != null && !Files.exists(root)) {
            throw new PdfDestinationUnavailableException(
                    dir,
                    "The configured PDF destination drive or root is currently unavailable: " + dir
                            + ". Reconnect the drive or choose another folder."
            );
        }

        if (Files.exists(dir)) {
            if (!Files.isDirectory(dir)) {
                throw new PdfDestinationUnavailableException(
                        dir,
                        "The configured PDF destination is not a folder: " + dir
                );
            }
            if (!Files.isWritable(dir)) {
                throw new PdfDestinationUnavailableException(
                        dir,
                        "The configured PDF destination folder is not writable: " + dir
                );
            }
            return;
        }

        if (!allowCreateIfMissing) {
            throw new PdfDestinationUnavailableException(
                    dir,
                    "The configured PDF save folder is currently unavailable: " + dir
                            + ". Please verify the folder/drive is connected or choose another destination."
            );
        }

        try {
            Files.createDirectories(dir);
        } catch (IOException | SecurityException ex) {
            throw new PdfDestinationUnavailableException(
                    dir,
                    "Unable to create the default PDF statements folder (" + dir + "): " + ex.getMessage(),
                    ex
            );
        }

        if (!Files.isDirectory(dir) || !Files.isWritable(dir)) {
            throw new PdfDestinationUnavailableException(
                    dir,
                    "The PDF statements folder is not writable: " + dir
            );
        }
    }

    private static Path resolveOutputPath(Path dir, String fileName, PdfOverwritePolicy policy) {
        Path candidate = dir.resolve(fileName);
        if (!Files.exists(candidate)) {
            return candidate;
        }

        return switch (policy) {
            case REPLACE_EXISTING -> candidate;
            case FAIL_IF_EXISTS -> throw new PdfFileAlreadyExistsException(
                    candidate,
                    "A PDF statement file already exists at: " + candidate
            );
            case CREATE_DISTINCT_FILENAME -> findDistinctFile(dir, fileName);
        };
    }

    private static Path findDistinctFile(Path dir, String fileName) {
        String stem = fileName.endsWith(".pdf") ? fileName.substring(0, fileName.length() - 4) : fileName;
        for (int counter = 2; counter <= 9999; counter++) {
            Path alt = dir.resolve(stem + " (" + counter + ").pdf");
            if (!Files.exists(alt)) {
                return alt;
            }
        }
        return dir.resolve(stem + "_" + UUID.randomUUID().toString().substring(0, 8) + ".pdf");
    }

    private static void writePdfAtomically(Path targetFile, byte[] pdfBytes) {
        Path parent = targetFile.getParent();
        if (parent == null) {
            throw new StorageException("Cannot resolve parent directory for PDF: " + targetFile);
        }

        Path tempFile = null;
        boolean moved = false;
        try {
            tempFile = parent.resolve("." + targetFile.getFileName() + "." + UUID.randomUUID() + ".tmp");
            Files.write(tempFile, pdfBytes);
            try {
                Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
            }
            moved = true;
        } catch (IOException | SecurityException ex) {
            throw new StorageException("Failed to write PDF file (" + targetFile + "): " + ex.getMessage(), ex);
        } finally {
            if (tempFile != null && !moved) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                    // Best-effort cleanup
                }
            }
        }
    }

    private static String sanitizeFilenamePart(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Statement";
        }
        String cleaned = raw.trim()
                .replaceAll("[\\\\/:*?\"<>|]+", "-")
                .replaceAll("\\s+", "_")
                .replaceAll("_+", "_")
                .replaceAll("-+", "-")
                .replaceAll("^[._-]+|[._-]+$", "");
        return cleaned.isEmpty() ? "Statement" : cleaned;
    }
}
