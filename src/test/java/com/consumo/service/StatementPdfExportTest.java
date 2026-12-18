package com.consumo.service;

import com.consumo.AppContext;
import com.consumo.backup.BackupRecord;
import com.consumo.model.AdditionalChargeInput;
import com.consumo.model.AllocationMethod;
import com.consumo.model.Consumer;
import com.consumo.model.PdfExportResult;
import com.consumo.model.PdfOverwritePolicy;
import com.consumo.model.PrintableBillingPacket;
import com.consumo.model.PrintableElectricitySection;
import com.consumo.model.PrintableHouseholdStatement;
import com.consumo.model.PrintableRoomSection;
import com.consumo.model.PrintableStatementChargeLine;
import com.consumo.model.PrintableWaterSection;
import com.consumo.model.ProviderWaterBill;
import com.consumo.model.StatementPdfLayoutMode;
import com.consumo.model.SubmeterReadingInput;
import com.consumo.model.UtilityType;
import com.consumo.model.WaterBillingCycle;
import com.consumo.pdf.StatementPdfRenderer;
import com.consumo.storage.AppPreferencesStore;
import com.consumo.storage.StorageConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StatementPdfExportTest {

    @Test
    void threeHouseholdsFitOnOneA4PortraitSheetWithFoldGuidesAndNoPrivateLeakage(@TempDir Path tempDir) throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("app"));
        AppContext ctx = AppContext.initialize(config);

        Consumer hhA = ctx.getConsumerService().registerConsumer("Household Alpha", "", "", List.of(UtilityType.WATER));
        Consumer hhB = ctx.getConsumerService().registerConsumer("Household Beta", "", "", List.of(UtilityType.WATER));
        Consumer hhC = ctx.getConsumerService().registerConsumer("Household Gamma", "", "", List.of(UtilityType.WATER));

        WaterBillingCycle finalized = ctx.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 10),
                LocalDate.of(2026, 12, 10),
                new BigDecimal("1000"),
                new BigDecimal("1030"),
                List.of(
                        new SubmeterReadingInput(hhA.id(), hhA.name(), new BigDecimal("10"), new BigDecimal("16")),
                        new SubmeterReadingInput(hhB.id(), hhB.name(), new BigDecimal("20"), new BigDecimal("25")),
                        new SubmeterReadingInput(hhC.id(), hhC.name(), new BigDecimal("30"), new BigDecimal("34"))
                ),
                null,
                new ProviderWaterBill(
                        "Laguna Water",
                        new BigDecimal("1200.00"),
                        new BigDecimal("150.00"),
                        new BigDecimal("50.00"),
                        BigDecimal.ZERO,
                        new BigDecimal("168.00"),
                        List.of(),
                        new BigDecimal("1568.00")
                ),
                List.of(new AdditionalChargeInput(
                        "Environmental Charges",
                        new BigDecimal("150.00"),
                        AllocationMethod.CONSUMPTION_BASED,
                        List.of(hhA.id(), hhB.id(), hhC.id()),
                        true
                ))
        ));

        Path defaultPdfDir = tempDir.resolve("Documents").resolve("Consumo").resolve("Statements");
        AppSettingsService settings = new AppSettingsService(ctx.getPreferencesStore(), defaultPdfDir);
        StatementPdfExportService exportService = new StatementPdfExportService(settings);

        assertFalse(Files.exists(defaultPdfDir));
        PdfExportResult result = exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.FAIL_IF_EXISTS);

        // Default folder was automatically created and filename reflects billing period
        assertTrue(Files.isDirectory(defaultPdfDir));
        assertTrue(Files.exists(result.filePath()));
        assertTrue(result.filePath().getFileName().toString().contains("2026-12"));
        assertTrue(result.filePath().getFileName().toString().endsWith(".pdf"));
        assertEquals(StatementPdfLayoutMode.COMPACT_THREE_PANEL, result.layoutMode());
        assertEquals(1, result.pageCount());
        assertEquals(3, result.statementCount());
        assertFalse(result.usedDetailedFallback());

        String pdfText = new String(Files.readAllBytes(result.filePath()), StandardCharsets.ISO_8859_1);
        assertValidPdfStructure(pdfText, 1);

        // A4 Portrait dimensions (210 x 297 mm = 595.28 x 841.89 pt) & subtle dashed fold guides
        assertTrue(pdfText.contains("/MediaBox [0 0 595.28 841.89]"));
        assertTrue(pdfText.contains("[4.00 4.00] 0 d"));

        // All 3 households present with Water breakdown, no empty Electricity/Room sections
        assertTrue(pdfText.contains("(Household Alpha)"));
        assertTrue(pdfText.contains("(Household Beta)"));
        assertTrue(pdfText.contains("(Household Gamma)"));
        assertTrue(pdfText.contains("(WATER)"));
        assertTrue(pdfText.contains("(Water Subtotal)"));
        assertFalse(pdfText.contains("(ELECTRICITY)"));
        assertFalse(pdfText.contains("(Electricity Subtotal)"));
        assertFalse(pdfText.contains("(ROOM)"));
        assertFalse(pdfText.contains("(Room Subtotal)"));

        // Must NOT leak provider breakdown, VAT, unaccounted water, or owner reconciliation
        assertFalse(pdfText.contains("Provider Subtotal"));
        assertFalse(pdfText.contains("Owner's Remaining"));
        assertFalse(pdfText.contains("Unaccounted Water"));
        assertFalse(pdfText.contains("(VAT)"));
    }

    @Test
    void multiUtilityHouseholdDisplaysAllApplicableSectionsAndSingleUtilityOmitsOthers() {
        PrintableWaterSection water = new PrintableWaterSection(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("10"),
                new BigDecimal("16"),
                new BigDecimal("6"),
                new BigDecimal("55.00"),
                new BigDecimal("330.00"),
                List.of(new PrintableStatementChargeLine("Environmental Charges", new BigDecimal("45.00"))),
                new BigDecimal("375.00")
        );
        PrintableElectricitySection electricity = new PrintableElectricitySection(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("100"),
                new BigDecimal("180"),
                new BigDecimal("80"),
                new BigDecimal("12.50"),
                new BigDecimal("1000.00"),
                List.of(new PrintableStatementChargeLine("Shared Hallway Light", new BigDecimal("50.00"))),
                new BigDecimal("1050.00")
        );
        PrintableRoomSection room = new PrintableRoomSection(
                "Monthly Room Rental (Unit 2B)",
                new BigDecimal("4500.00"),
                List.of(),
                new BigDecimal("4500.00")
        );

        PrintableHouseholdStatement allThree = new PrintableHouseholdStatement(
                "ST001", "BL001", "C001", "Unit 2B Family", "2026-12", LocalDate.of(2026, 12, 2),
                water, electricity, room, new BigDecimal("5925.00")
        );
        PrintableHouseholdStatement waterOnly = new PrintableHouseholdStatement(
                "ST002", "BL001", "C002", "Unit 1A Studio", "2026-12", LocalDate.of(2026, 12, 2),
                water, null, null, new BigDecimal("375.00")
        );

        StatementPdfRenderer renderer = new StatementPdfRenderer();

        // Combined packet fits on one compact A4 sheet
        StatementPdfRenderer.RenderedPdfDocument combinedDoc = renderer.render(
                new PrintableBillingPacket("BL001", "2026-12", LocalDate.of(2026, 12, 2), List.of(allThree, waterOnly))
        );
        assertEquals(StatementPdfLayoutMode.COMPACT_THREE_PANEL, combinedDoc.layoutMode());
        assertEquals(1, combinedDoc.pageCount());
        String combinedText = new String(combinedDoc.pdfBytes(), StandardCharsets.ISO_8859_1);
        assertTrue(combinedText.contains("(WATER)"));
        assertTrue(combinedText.contains("(ELECTRICITY)"));
        assertTrue(combinedText.contains("(ROOM)"));
        assertTrue(combinedText.contains("(Monthly Room Rental \\(Unit 2B\\))"));
        assertTrue(combinedText.contains("(PHP 5925.00)"));
        assertTrue(combinedText.contains("(PHP 375.00)"));

        // Single-utility household rendered alone must NOT show Electricity or Room headers
        StatementPdfRenderer.RenderedPdfDocument waterOnlyDoc = renderer.render(
                new PrintableBillingPacket("BL001", "2026-12", LocalDate.of(2026, 12, 2), List.of(waterOnly))
        );
        String waterOnlyText = new String(waterOnlyDoc.pdfBytes(), StandardCharsets.ISO_8859_1);
        assertTrue(waterOnlyText.contains("(WATER)"));
        assertTrue(waterOnlyText.contains("(Water Subtotal)"));
        assertFalse(waterOnlyText.contains("(ELECTRICITY)"));
        assertFalse(waterOnlyText.contains("(ROOM)"));
    }

    @Test
    void unusuallyLongStatementAutomaticallyUsesDetailedFullPageLayoutWithoutClipping() {
        List<PrintableStatementChargeLine> manyCharges = new ArrayList<>();
        BigDecimal extraSum = BigDecimal.ZERO;
        for (int i = 1; i <= 26; i++) {
            BigDecimal amt = new BigDecimal("10.00");
            manyCharges.add(new PrintableStatementChargeLine(
                    "Itemized Special Assessment Charge #" + i + " — Building Maintenance Reserve",
                    amt
            ));
            extraSum = extraSum.add(amt);
        }

        PrintableWaterSection longWater = new PrintableWaterSection(
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("10"),
                new BigDecimal("20"),
                new BigDecimal("10"),
                new BigDecimal("55.00"),
                new BigDecimal("550.00"),
                manyCharges,
                new BigDecimal("550.00").add(extraSum)
        );

        PrintableHouseholdStatement longHousehold = new PrintableHouseholdStatement(
                "ST001", "BL010", "C001", "Long Statement Household", "2026-12", LocalDate.of(2026, 12, 3),
                longWater, null, null, longWater.waterSubtotal()
        );
        PrintableHouseholdStatement normalHousehold = new PrintableHouseholdStatement(
                "ST002", "BL010", "C002", "Short Statement Household", "2026-12", LocalDate.of(2026, 12, 3),
                new PrintableWaterSection(
                        LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1),
                        BigDecimal.ZERO, new BigDecimal("5"), new BigDecimal("5"),
                        new BigDecimal("55.00"), new BigDecimal("275.00"), List.of(), new BigDecimal("275.00")
                ),
                null, null, new BigDecimal("275.00")
        );

        StatementPdfRenderer renderer = new StatementPdfRenderer();
        StatementPdfRenderer.RenderedPdfDocument doc = renderer.render(
                new PrintableBillingPacket("BL010", "2026-12", LocalDate.of(2026, 12, 3), List.of(longHousehold, normalHousehold))
        );

        assertEquals(StatementPdfLayoutMode.DETAILED_FULL_PAGE, doc.layoutMode());
        assertTrue(doc.usedDetailedFallback());
        assertTrue(doc.pageCount() >= 2);

        String pdfText = new String(doc.pdfBytes(), StandardCharsets.ISO_8859_1);
        assertValidPdfStructure(pdfText, doc.pageCount());

        // Every single charge item #1 through #26 must appear (no clipping/truncation)
        for (int i = 1; i <= 26; i++) {
            assertTrue(pdfText.contains("#" + i + " "), "Missing charge item #" + i + " in detailed PDF");
        }
        assertTrue(pdfText.contains("(Long Statement Household)"));
        assertTrue(pdfText.contains("(Short Statement Household)"));
    }

    @Test
    void historicalPdfExportRemainsUnchangedAfterConsumerRateAndSettingsUpdates(@TempDir Path tempDir) throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("app"));
        AppContext ctx = AppContext.initialize(config);

        Consumer hh = ctx.getConsumerService().registerConsumer("Original Household Name", "", "", List.of(UtilityType.WATER));
        WaterBillingCycle finalized = ctx.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-11",
                LocalDate.of(2026, 10, 10),
                LocalDate.of(2026, 11, 10),
                new BigDecimal("500"),
                new BigDecimal("510"),
                List.of(new SubmeterReadingInput(hh.id(), hh.name(), new BigDecimal("10"), new BigDecimal("15"))),
                null,
                new ProviderWaterBill(new BigDecimal("500.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("500.00")),
                List.of()
        ));

        // Mutate live consumer name, water rate, and provider settings AFTER finalization
        ctx.getConsumerService().updateConsumerDetails(hh.id(), "Renamed Household Later", "09170000000", "new@example.com");
        ctx.getWaterRateService().updateDefaultRate(new BigDecimal("88.00"), LocalDate.of(2026, 12, 1), "Future hike");
        ctx.getAppSettingsService().setDefaultWaterProviderName("Manila Water");

        WaterBillingCycle reloadedBill = ctx.getWaterBillingService().getAllFinalizedBills().get(0);
        Path pdfOutDir = tempDir.resolve("out");
        Files.createDirectories(pdfOutDir);

        AppSettingsService settings = new AppSettingsService(ctx.getPreferencesStore(), pdfOutDir);
        StatementPdfExportService exportService = new StatementPdfExportService(settings);
        PdfExportResult result = exportService.exportWaterBillingCycle(reloadedBill, PdfOverwritePolicy.FAIL_IF_EXISTS);

        String pdfText = new String(Files.readAllBytes(result.filePath()), StandardCharsets.ISO_8859_1);
        assertTrue(pdfText.contains("(Original Household Name)"));
        assertFalse(pdfText.contains("Renamed Household Later"));
        assertTrue(pdfText.contains("PHP 55.00/m"));
        assertFalse(pdfText.contains("88.00"));
        assertTrue(pdfText.contains("(PHP 275.00)"));

        // Exporting must not alter finalized billing records
        assertEquals(reloadedBill, ctx.getWaterBillingService().getAllFinalizedBills().get(0));
    }

    @Test
    void destinationSettingsPersistAcrossRestartHandleUnavailableSafelyAndPreventSilentOverwrite(@TempDir Path tempDir) throws IOException {
        StorageConfig config = StorageConfig.fromRoot(tempDir.resolve("app"));
        AppContext ctx = AppContext.initialize(config);

        Path defaultDir = tempDir.resolve("default-statements");
        Path customDir = tempDir.resolve("custom-usb-statements");
        Files.createDirectories(customDir);

        // 1. Default destination and custom persistence across restart
        AppSettingsService settings1 = new AppSettingsService(ctx.getPreferencesStore(), defaultDir);
        assertEquals(defaultDir.toAbsolutePath().normalize(), settings1.getPdfStatementsDirectory());
        assertFalse(settings1.isUsingCustomPdfStatementsDirectory());

        settings1.setPdfStatementsDirectory(customDir);
        assertTrue(settings1.isUsingCustomPdfStatementsDirectory());
        assertEquals(customDir.toAbsolutePath().normalize(), settings1.getPdfStatementsDirectory());

        // Simulate app restart with fresh AppPreferencesStore & AppSettingsService
        AppPreferencesStore restartedStore = new AppPreferencesStore(config);
        AppSettingsService settings2 = new AppSettingsService(restartedStore, defaultDir);
        assertTrue(settings2.isUsingCustomPdfStatementsDirectory());
        assertEquals(customDir.toAbsolutePath().normalize(), settings2.getPdfStatementsDirectory());

        // Backup & restore preserves settings.properties including custom PDF destination
        BackupRecord backup = ctx.getBackupService().createBackup();
        settings2.resetPdfStatementsDirectoryToDefault();
        assertFalse(settings2.isUsingCustomPdfStatementsDirectory());
        ctx.getBackupService().restoreBackup(backup.directory());
        AppSettingsService settingsAfterRestore = new AppSettingsService(new AppPreferencesStore(config), defaultDir);
        assertEquals(customDir.toAbsolutePath().normalize(), settingsAfterRestore.getPdfStatementsDirectory());

        // Create a finalized bill to test export, overwrite protection, and unavailable destination
        Consumer hh = ctx.getConsumerService().registerConsumer("Household One", "", "", List.of(UtilityType.WATER));
        WaterBillingCycle finalized = ctx.getWaterBillingService().finalizeBillingCycle(new WaterBillingRequest(
                "2026-12",
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 12, 1),
                new BigDecimal("100"),
                new BigDecimal("110"),
                List.of(new SubmeterReadingInput(hh.id(), hh.name(), BigDecimal.ZERO, new BigDecimal("5"))),
                null,
                new ProviderWaterBill(new BigDecimal("300.00"), BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("300.00")),
                List.of()
        ));

        StatementPdfExportService exportService = new StatementPdfExportService(settingsAfterRestore);

        // 2. First export succeeds into customDir
        PdfExportResult first = exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.FAIL_IF_EXISTS);
        assertEquals(customDir.toAbsolutePath().normalize(), first.filePath().getParent());
        byte[] originalBytes = Files.readAllBytes(first.filePath());

        // 3. Existing PDF is NOT silently overwritten when FAIL_IF_EXISTS is used
        assertThrows(
                PdfFileAlreadyExistsException.class,
                () -> exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.FAIL_IF_EXISTS)
        );
        assertEquals(originalBytes.length, Files.size(first.filePath()));

        // 4. CREATE_DISTINCT_FILENAME generates a second copy without touching original
        PdfExportResult secondCopy = exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.CREATE_DISTINCT_FILENAME);
        assertTrue(secondCopy.filePath().getFileName().toString().contains("(2).pdf"));
        assertTrue(Files.exists(first.filePath()));
        assertTrue(Files.exists(secondCopy.filePath()));

        // 5. REPLACE_EXISTING explicitly overwrites the target file
        PdfExportResult replaced = exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.REPLACE_EXISTING);
        assertEquals(first.filePath(), replaced.filePath());

        // 6. Resetting destination to default must NOT move or delete existing PDFs
        settingsAfterRestore.resetPdfStatementsDirectoryToDefault();
        assertTrue(Files.exists(first.filePath()));
        assertTrue(Files.exists(secondCopy.filePath()));

        // 7. Unavailable custom destination throws PdfDestinationUnavailableException and NEVER redirects to default
        Path removableDir = tempDir.resolve("removable-drive");
        Files.createDirectories(removableDir);
        settingsAfterRestore.setPdfStatementsDirectory(removableDir);
        Files.delete(removableDir); // Simulate unplugged USB drive / removed folder

        assertFalse(exportService.isConfiguredDestinationAvailable());
        PdfDestinationUnavailableException ex = assertThrows(
                PdfDestinationUnavailableException.class,
                () -> exportService.exportWaterBillingCycle(finalized, PdfOverwritePolicy.CREATE_DISTINCT_FILENAME)
        );
        assertEquals(removableDir.toAbsolutePath().normalize(), ex.getUnavailablePath());
        assertFalse(Files.exists(defaultDir), "Export must never silently redirect to the default folder");
    }

    private static void assertValidPdfStructure(String pdfText, int expectedPages) {
        assertTrue(pdfText.startsWith("%PDF-1.4\n"), "Must start with %PDF-1.4 header");
        assertTrue(pdfText.contains("/Type /Catalog"));
        assertTrue(pdfText.contains("/Type /Pages"));
        assertTrue(pdfText.contains("/Count " + expectedPages));
        assertTrue(pdfText.contains("xref\n"));
        assertTrue(pdfText.contains("trailer\n"));
        assertTrue(pdfText.contains("startxref\n"));
        assertTrue(pdfText.endsWith("%%EOF\n"));
    }
}
