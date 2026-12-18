package com.consumo.pdf;

import com.consumo.model.PrintableBillingPacket;
import com.consumo.model.PrintableElectricitySection;
import com.consumo.model.PrintableHouseholdStatement;
import com.consumo.model.PrintableRoomSection;
import com.consumo.model.PrintableStatementChargeLine;
import com.consumo.model.PrintableWaterSection;
import com.consumo.model.StatementPdfLayoutMode;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Renders a finalized {@link PrintableBillingPacket} into a print-ready A4 portrait PDF.
 *
 * <p>Default layout places up to three households per A4 portrait sheet in equal horizontal
 * panels separated by subtle fold guides for folding into thirds. If any household statement
 * cannot fit legibly without shrinking text or clipping, the renderer automatically switches
 * to a detailed full-page A4 layout with multi-page continuation support.</p>
 */
public final class StatementPdfRenderer {

    private static final double PAGE_W = SimplePdfWriter.A4_WIDTH_PT;
    private static final double PAGE_H = SimplePdfWriter.A4_HEIGHT_PT;
    private static final double PANEL_H = PAGE_H / 3.0; // 280.63 pt (99 mm)

    // Compact 3-panel geometry (printer-safe margins + fold clearance)
    private static final double COMPACT_MARGIN_X = 36.0;
    private static final double COMPACT_WIDTH = PAGE_W - (2.0 * COMPACT_MARGIN_X);
    private static final double COMPACT_OUTER_PAD_Y = 18.0;
    private static final double COMPACT_FOLD_PAD_Y = 14.0;
    private static final double COMPACT_USABLE_H = PANEL_H - COMPACT_OUTER_PAD_Y - COMPACT_FOLD_PAD_Y; // ~248.63 pt
    private static final double COMPACT_HEADER_H = 18.0;
    private static final double COMPACT_HOUSEHOLD_H = 17.0;
    private static final double COMPACT_TOTAL_H = 22.0;
    private static final double COMPACT_CHROME_GAP = 17.0; // spacing between header, household, sections, total bar
    private static final double COMPACT_SECTIONS_BUDGET_H =
            COMPACT_USABLE_H - COMPACT_HEADER_H - COMPACT_HOUSEHOLD_H - COMPACT_TOTAL_H - COMPACT_CHROME_GAP - 4.0;

    // Compact typography (never shrunk below 8.0 pt)
    private static final double COMPACT_BODY_FONT = 8.5;
    private static final double COMPACT_BODY_LEADING = 11.2;
    private static final double COMPACT_SEC_TITLE_FONT = 8.5;
    private static final double COMPACT_SEC_TITLE_H = 12.5;
    private static final double COMPACT_SEC_GAP = 6.0;
    private static final double COMPACT_AMOUNT_COL_W = 104.0;

    // Detailed full-page geometry & typography
    private static final double DETAIL_MARGIN_X = 42.0;
    private static final double DETAIL_MARGIN_TOP = 42.0;
    private static final double DETAIL_MARGIN_BOTTOM = 42.0;
    private static final double DETAIL_WIDTH = PAGE_W - (2.0 * DETAIL_MARGIN_X);
    private static final double DETAIL_BODY_FONT = 10.0;
    private static final double DETAIL_BODY_LEADING = 14.5;
    private static final double DETAIL_SEC_TITLE_FONT = 10.5;
    private static final double DETAIL_SEC_TITLE_H = 17.0;
    private static final double DETAIL_SEC_GAP = 12.0;
    private static final double DETAIL_AMOUNT_COL_W = 125.0;

    // Print-friendly neutral ink palette (crisp in monochrome and color)
    private static final double[] INK_DARK = {0.10, 0.13, 0.18};
    private static final double[] INK_MUTED = {0.38, 0.43, 0.50};
    private static final double[] ACCENT_DARK = {0.14, 0.27, 0.44};
    private static final double[] RULE_LIGHT = {0.80, 0.84, 0.88};
    private static final double[] FOLD_GUIDE = {0.72, 0.75, 0.79};
    private static final double[] FILL_TINT = {0.95, 0.96, 0.98};
    private static final double[] FILL_TOTAL = {0.93, 0.95, 0.98};

    /**
     * Rendered PDF payload and layout metadata.
     */
    public record RenderedPdfDocument(
            byte[] pdfBytes,
            StatementPdfLayoutMode layoutMode,
            int pageCount,
            boolean usedDetailedFallback
    ) {
    }

    /**
     * Renders the billing packet using the default three-panel A4 layout when all households
     * fit legibly, or automatically falls back to the detailed full-page A4 layout if any
     * statement is too long.
     */
    public RenderedPdfDocument render(PrintableBillingPacket packet) {
        return render(packet, null);
    }

    /**
     * Renders the billing packet with an optional explicit layout override ({@code null} = auto).
     */
    public RenderedPdfDocument render(PrintableBillingPacket packet, StatementPdfLayoutMode requestedMode) {
        Objects.requireNonNull(packet, "PrintableBillingPacket must not be null.");

        boolean allFitCompact = canAllFitInCompactPanels(packet.statements());
        StatementPdfLayoutMode resolvedMode;
        boolean usedFallback = false;

        if (requestedMode == StatementPdfLayoutMode.DETAILED_FULL_PAGE) {
            resolvedMode = StatementPdfLayoutMode.DETAILED_FULL_PAGE;
        } else if (requestedMode == StatementPdfLayoutMode.COMPACT_THREE_PANEL) {
            if (allFitCompact) {
                resolvedMode = StatementPdfLayoutMode.COMPACT_THREE_PANEL;
            } else {
                // Never clip or excessively shrink text — fall back gracefully.
                resolvedMode = StatementPdfLayoutMode.DETAILED_FULL_PAGE;
                usedFallback = true;
            }
        } else {
            if (allFitCompact) {
                resolvedMode = StatementPdfLayoutMode.COMPACT_THREE_PANEL;
            } else {
                resolvedMode = StatementPdfLayoutMode.DETAILED_FULL_PAGE;
                usedFallback = true;
            }
        }

        SimplePdfWriter writer = new SimplePdfWriter(PAGE_W, PAGE_H);
        if (resolvedMode == StatementPdfLayoutMode.COMPACT_THREE_PANEL) {
            renderCompactThreePanel(writer, packet);
        } else {
            renderDetailedFullPage(writer, packet);
        }

        return new RenderedPdfDocument(
                writer.toPdfBytes(),
                resolvedMode,
                writer.pageCount(),
                usedFallback
        );
    }

    /**
     * Returns {@code true} if every household statement in {@code statements} fits legibly
     * within one 1/3 A4 horizontal panel at standard compact typography.
     */
    public boolean canAllFitInCompactPanels(List<PrintableHouseholdStatement> statements) {
        for (PrintableHouseholdStatement statement : statements) {
            double needed = measureSectionsHeight(
                    statement,
                    COMPACT_WIDTH,
                    COMPACT_AMOUNT_COL_W,
                    COMPACT_BODY_FONT,
                    COMPACT_BODY_LEADING,
                    COMPACT_SEC_TITLE_H,
                    COMPACT_SEC_GAP
            );
            if (needed > COMPACT_SECTIONS_BUDGET_H) {
                return false;
            }
        }
        return true;
    }

    private void renderCompactThreePanel(SimplePdfWriter writer, PrintableBillingPacket packet) {
        List<PrintableHouseholdStatement> statements = packet.statements();
        for (int pageStart = 0; pageStart < statements.size(); pageStart += 3) {
            SimplePdfWriter.PageCanvas page = writer.newPage();

            // Subtle horizontal fold guides dividing the A4 sheet into exact thirds
            drawFoldGuide(page, PANEL_H * 2.0);
            drawFoldGuide(page, PANEL_H);

            int pageEnd = Math.min(pageStart + 3, statements.size());
            for (int slot = 0; slot < (pageEnd - pageStart); slot++) {
                PrintableHouseholdStatement statement = statements.get(pageStart + slot);
                drawCompactPanel(page, statement, slot);
            }
        }
    }

    private void drawFoldGuide(SimplePdfWriter.PageCanvas page, double y) {
        // Subtle dashed fold guide across printable span + tiny outer margin tick marks
        page.drawLine(10.0, y, 16.0, y, 0.7, FOLD_GUIDE[0], FOLD_GUIDE[1], FOLD_GUIDE[2]);
        page.drawDashedLine(20.0, y, PAGE_W - 20.0, y, 0.55, 4.0, 4.0, FOLD_GUIDE[0], FOLD_GUIDE[1], FOLD_GUIDE[2]);
        page.drawLine(PAGE_W - 16.0, y, PAGE_W - 10.0, y, 0.7, FOLD_GUIDE[0], FOLD_GUIDE[1], FOLD_GUIDE[2]);
    }

    private void drawCompactPanel(
            SimplePdfWriter.PageCanvas page,
            PrintableHouseholdStatement statement,
            int slotIndex
    ) {
        // slotIndex 0 = top third, 1 = middle third, 2 = bottom third
        double panelBottom = PAGE_H - ((slotIndex + 1) * PANEL_H);
        double panelTop = PAGE_H - (slotIndex * PANEL_H);

        double padTop = (slotIndex == 0) ? COMPACT_OUTER_PAD_Y : COMPACT_FOLD_PAD_Y;
        double padBottom = (slotIndex == 2) ? COMPACT_OUTER_PAD_Y : COMPACT_FOLD_PAD_Y;

        double leftX = COMPACT_MARGIN_X;
        double rightX = leftX + COMPACT_WIDTH;
        double contentTop = panelTop - padTop;
        double contentBottom = panelBottom + padBottom;

        // 1. Compact Header Bar
        double headerBottom = contentTop - COMPACT_HEADER_H;
        page.drawRectFilled(leftX, headerBottom, COMPACT_WIDTH, COMPACT_HEADER_H, FILL_TINT[0], FILL_TINT[1], FILL_TINT[2]);
        page.drawLine(leftX, headerBottom, rightX, headerBottom, 0.7, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);

        double headerBaseline = headerBottom + 5.5;
        page.drawTextLeft("CONSUMO", leftX + 6.0, headerBaseline, 9.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
        double brandW = SimplePdfWriter.measureTextWidth("CONSUMO", 9.5, true);
        page.drawTextLeft("  \u2022  UTILITY STATEMENT", leftX + 6.0 + brandW, headerBaseline, 7.5, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        String rightHeader = "Period: " + statement.billingPeriodLabel() + "   |   Ref: " + statement.billId();
        page.drawTextRight(rightHeader, rightX - 6.0, headerBaseline, 8.0, false, INK_DARK[0], INK_DARK[1], INK_DARK[2]);

        // 2. Household Identity Row
        double hhBaseline = headerBottom - 13.5;
        page.drawTextLeft(statement.householdName(), leftX + 2.0, hhBaseline, 11.0, true, INK_DARK[0], INK_DARK[1], INK_DARK[2]);
        double nameW = SimplePdfWriter.measureTextWidth(statement.householdName(), 11.0, true);
        page.drawTextLeft("  (" + statement.consumerId() + ")", leftX + 2.0 + nameW, hhBaseline, 8.5, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        String dateInfo = statement.finalizedDate() != null
                ? "Finalized: " + statement.finalizedDate()
                : "Statement: " + statement.statementId();
        page.drawTextRight(dateInfo, rightX - 2.0, hhBaseline, 8.0, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        double dividerY = hhBaseline - 5.0;
        page.drawLine(leftX, dividerY, rightX, dividerY, 0.5, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);

        // 3. Dynamic Utility Sections (only applicable sections rendered)
        double cursorY = dividerY - 4.0;
        List<SectionBlock> blocks = buildSectionBlocks(
                statement,
                COMPACT_WIDTH,
                COMPACT_AMOUNT_COL_W,
                COMPACT_BODY_FONT
        );
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) {
                cursorY -= COMPACT_SEC_GAP;
            }
            cursorY = drawSectionBlock(
                    page,
                    blocks.get(i),
                    leftX,
                    rightX,
                    cursorY,
                    COMPACT_SEC_TITLE_FONT,
                    COMPACT_SEC_TITLE_H,
                    COMPACT_BODY_FONT,
                    COMPACT_BODY_LEADING
            );
        }

        // 4. Total Amount Due Footer Bar (anchored cleanly at panel bottom)
        double totalBottom = contentBottom;
        page.drawRectFilled(leftX, totalBottom, COMPACT_WIDTH, COMPACT_TOTAL_H, FILL_TOTAL[0], FILL_TOTAL[1], FILL_TOTAL[2]);
        page.drawRectStroked(leftX, totalBottom, COMPACT_WIDTH, COMPACT_TOTAL_H, 0.8, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);

        double totalBaseline = totalBottom + 7.0;
        page.drawTextLeft("TOTAL AMOUNT DUE", leftX + 8.0, totalBaseline, 9.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
        page.drawTextRight(formatMoney(statement.totalAmountDue()), rightX - 8.0, totalBaseline, 10.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
    }

    private void renderDetailedFullPage(SimplePdfWriter writer, PrintableBillingPacket packet) {
        for (PrintableHouseholdStatement statement : packet.statements()) {
            renderSingleDetailedHousehold(writer, statement);
        }
    }

    private void renderSingleDetailedHousehold(
            SimplePdfWriter writer,
            PrintableHouseholdStatement statement
    ) {
        List<SectionBlock> blocks = buildSectionBlocks(
                statement,
                DETAIL_WIDTH,
                DETAIL_AMOUNT_COL_W,
                DETAIL_BODY_FONT
        );

        double leftX = DETAIL_MARGIN_X;
        double rightX = leftX + DETAIL_WIDTH;
        double totalBarHeight = 30.0;
        double footerReserve = DETAIL_MARGIN_BOTTOM + 22.0;
        double minBodyYBeforeTotal = DETAIL_MARGIN_BOTTOM + totalBarHeight + 36.0;

        int pageNumberForHousehold = 1;
        SimplePdfWriter.PageCanvas page = writer.newPage();
        double cursorY = drawDetailedPageHeader(page, statement, leftX, rightX, false);

        for (int bIdx = 0; bIdx < blocks.size(); bIdx++) {
            SectionBlock block = blocks.get(bIdx);
            if (bIdx > 0) {
                cursorY -= DETAIL_SEC_GAP;
            }

            // Ensure section heading + at least its first row fit on the current page
            double firstRowHeight = block.rows().isEmpty() ? 0.0 : block.rows().get(0).lines().size() * DETAIL_BODY_LEADING;
            if (cursorY - (DETAIL_SEC_TITLE_H + firstRowHeight) < footerReserve) {
                drawContinuationFooter(page, leftX, rightX, pageNumberForHousehold, true);
                pageNumberForHousehold++;
                page = writer.newPage();
                cursorY = drawDetailedPageHeader(page, statement, leftX, rightX, true);
            }

            cursorY = drawSectionTitle(page, block.title(), leftX, rightX, cursorY, DETAIL_SEC_TITLE_FONT, DETAIL_SEC_TITLE_H);

            for (RenderedRow row : block.rows()) {
                double rowH = row.lines().size() * DETAIL_BODY_LEADING + (row.isSubtotal() ? 4.0 : 0.0);
                if (cursorY - rowH < footerReserve) {
                    drawContinuationFooter(page, leftX, rightX, pageNumberForHousehold, true);
                    pageNumberForHousehold++;
                    page = writer.newPage();
                    cursorY = drawDetailedPageHeader(page, statement, leftX, rightX, true);
                    cursorY = drawSectionTitle(page, block.title() + " (Continued)", leftX, rightX, cursorY, DETAIL_SEC_TITLE_FONT, DETAIL_SEC_TITLE_H);
                }
                cursorY = drawRow(page, row, leftX, rightX, cursorY, DETAIL_BODY_FONT, DETAIL_BODY_LEADING);
            }
        }

        // Place Total Amount Due bar (move to a continuation page if there isn't room)
        if (cursorY < minBodyYBeforeTotal) {
            drawContinuationFooter(page, leftX, rightX, pageNumberForHousehold, true);
            pageNumberForHousehold++;
            page = writer.newPage();
            cursorY = drawDetailedPageHeader(page, statement, leftX, rightX, true);
        }

        double totalBarTop = Math.min(cursorY - 14.0, PAGE_H - 180.0);
        double totalBarBottom = Math.max(DETAIL_MARGIN_BOTTOM + 22.0, totalBarTop - totalBarHeight);
        page.drawRectFilled(leftX, totalBarBottom, DETAIL_WIDTH, totalBarHeight, FILL_TOTAL[0], FILL_TOTAL[1], FILL_TOTAL[2]);
        page.drawRectStroked(leftX, totalBarBottom, DETAIL_WIDTH, totalBarHeight, 1.0, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);

        double totalBaseline = totalBarBottom + 10.0;
        page.drawTextLeft("TOTAL AMOUNT DUE", leftX + 12.0, totalBaseline, 11.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
        page.drawTextRight(formatMoney(statement.totalAmountDue()), rightX - 12.0, totalBaseline, 12.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);

        drawContinuationFooter(page, leftX, rightX, pageNumberForHousehold, false);
    }

    private double drawDetailedPageHeader(
            SimplePdfWriter.PageCanvas page,
            PrintableHouseholdStatement statement,
            double leftX,
            double rightX,
            boolean continued
    ) {
        double topY = PAGE_H - DETAIL_MARGIN_TOP;
        double barH = 28.0;
        double barBottom = topY - barH;
        page.drawRectFilled(leftX, barBottom, DETAIL_WIDTH, barH, FILL_TINT[0], FILL_TINT[1], FILL_TINT[2]);
        page.drawLine(leftX, barBottom, rightX, barBottom, 0.8, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);

        double barBase = barBottom + 9.5;
        page.drawTextLeft("CONSUMO", leftX + 10.0, barBase, 11.5, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
        double bw = SimplePdfWriter.measureTextWidth("CONSUMO", 11.5, true);
        String subtitle = continued ? "  \u2022  DETAILED UTILITY STATEMENT (CONTINUED)" : "  \u2022  DETAILED UTILITY STATEMENT";
        page.drawTextLeft(subtitle, leftX + 10.0 + bw, barBase, 8.5, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        String ref = "Period: " + statement.billingPeriodLabel() + "   |   Ref: " + statement.billId();
        page.drawTextRight(ref, rightX - 10.0, barBase, 9.0, false, INK_DARK[0], INK_DARK[1], INK_DARK[2]);

        double hhBase = barBottom - 20.0;
        page.drawTextLeft(statement.householdName(), leftX + 2.0, hhBase, 13.5, true, INK_DARK[0], INK_DARK[1], INK_DARK[2]);
        double nw = SimplePdfWriter.measureTextWidth(statement.householdName(), 13.5, true);
        page.drawTextLeft("  (" + statement.consumerId() + ")", leftX + 2.0 + nw, hhBase, 9.5, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        String rightMeta = statement.finalizedDate() != null
                ? "Finalized: " + statement.finalizedDate()
                : "Statement: " + statement.statementId();
        page.drawTextRight(rightMeta, rightX - 2.0, hhBase, 9.0, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);

        double dividerY = hhBase - 8.0;
        page.drawLine(leftX, dividerY, rightX, dividerY, 0.7, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);
        return dividerY - 10.0;
    }

    private void drawContinuationFooter(
            SimplePdfWriter.PageCanvas page,
            double leftX,
            double rightX,
            int pageNum,
            boolean morePagesFollow
    ) {
        double y = DETAIL_MARGIN_BOTTOM - 10.0;
        page.drawLine(leftX, y + 10.0, rightX, y + 10.0, 0.4, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);
        String leftText = morePagesFollow
                ? "Continued on next page..."
                : "Consumo Household Utility Statement — Detailed Layout";
        page.drawTextLeft(leftText, leftX, y, 8.0, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);
        page.drawTextRight("Page " + pageNum, rightX, y, 8.0, false, INK_MUTED[0], INK_MUTED[1], INK_MUTED[2]);
    }

    private double measureSectionsHeight(
            PrintableHouseholdStatement statement,
            double totalWidth,
            double amountColWidth,
            double bodyFont,
            double bodyLeading,
            double sectionTitleH,
            double sectionGap
    ) {
        List<SectionBlock> blocks = buildSectionBlocks(statement, totalWidth, amountColWidth, bodyFont);
        double height = 0.0;
        for (int i = 0; i < blocks.size(); i++) {
            if (i > 0) {
                height += sectionGap;
            }
            height += sectionTitleH;
            for (RenderedRow row : blocks.get(i).rows()) {
                height += row.lines().size() * bodyLeading;
                if (row.isSubtotal()) {
                    height += 3.0;
                }
            }
        }
        return height;
    }

    private List<SectionBlock> buildSectionBlocks(
            PrintableHouseholdStatement statement,
            double totalWidth,
            double amountColWidth,
            double bodyFont
    ) {
        List<SectionBlock> blocks = new ArrayList<>();
        double descMaxW = totalWidth - amountColWidth - 10.0;
        double fullLineW = totalWidth - 4.0;

        if (statement.hasWater()) {
            PrintableWaterSection w = statement.waterSection();
            List<RenderedRow> rows = new ArrayList<>();
            String meterLine = "Meter (" + w.previousReadingDate() + " to " + w.currentReadingDate() + "): "
                    + fmtNum(w.previousReading()) + " -> " + fmtNum(w.currentReading()) + " m\u00B3"
                    + "   |   Usage: " + fmtNum(w.consumptionCubicMeters()) + " m\u00B3 @ "
                    + formatMoney(w.appliedRate()) + "/m\u00B3";
            rows.add(new RenderedRow(
                    SimplePdfWriter.wrapText(meterLine, fullLineW, bodyFont, false),
                    null,
                    false,
                    true,
                    false
            ));
            rows.add(itemRow("Water Charge", w.waterCharge(), descMaxW, bodyFont, false));
            for (PrintableStatementChargeLine line : w.additionalCharges()) {
                rows.add(itemRow(line.description(), line.amount(), descMaxW, bodyFont, false));
            }
            rows.add(itemRow("Water Subtotal", w.waterSubtotal(), descMaxW, bodyFont, true));
            blocks.add(new SectionBlock("WATER", rows));
        }

        if (statement.hasElectricity()) {
            PrintableElectricitySection e = statement.electricitySection();
            List<RenderedRow> rows = new ArrayList<>();
            String meterLine = "Meter (" + e.previousReadingDate() + " to " + e.currentReadingDate() + "): "
                    + fmtNum(e.previousReading()) + " -> " + fmtNum(e.currentReading()) + " kWh"
                    + "   |   Usage: " + fmtNum(e.consumptionKwh()) + " kWh @ "
                    + formatMoney(e.appliedRate()) + "/kWh";
            rows.add(new RenderedRow(
                    SimplePdfWriter.wrapText(meterLine, fullLineW, bodyFont, false),
                    null,
                    false,
                    true,
                    false
            ));
            rows.add(itemRow("Electricity Charge", e.electricityCharge(), descMaxW, bodyFont, false));
            for (PrintableStatementChargeLine line : e.additionalCharges()) {
                rows.add(itemRow(line.description(), line.amount(), descMaxW, bodyFont, false));
            }
            rows.add(itemRow("Electricity Subtotal", e.electricitySubtotal(), descMaxW, bodyFont, true));
            blocks.add(new SectionBlock("ELECTRICITY", rows));
        }

        if (statement.hasRoom()) {
            PrintableRoomSection r = statement.roomSection();
            List<RenderedRow> rows = new ArrayList<>();
            rows.add(itemRow(r.description(), r.monthlyRoomCharge(), descMaxW, bodyFont, false));
            for (PrintableStatementChargeLine line : r.additionalCharges()) {
                rows.add(itemRow(line.description(), line.amount(), descMaxW, bodyFont, false));
            }
            rows.add(itemRow("Room Subtotal", r.roomSubtotal(), descMaxW, bodyFont, true));
            blocks.add(new SectionBlock("ROOM", rows));
        }

        return blocks;
    }

    private RenderedRow itemRow(
            String description,
            BigDecimal amount,
            double descMaxWidth,
            double bodyFont,
            boolean isSubtotal
    ) {
        List<String> lines = SimplePdfWriter.wrapText(description, descMaxWidth, bodyFont, isSubtotal);
        return new RenderedRow(lines, formatMoney(amount), isSubtotal, false, isSubtotal);
    }

    private double drawSectionBlock(
            SimplePdfWriter.PageCanvas page,
            SectionBlock block,
            double leftX,
            double rightX,
            double startY,
            double titleFont,
            double titleH,
            double bodyFont,
            double bodyLeading
    ) {
        double y = drawSectionTitle(page, block.title(), leftX, rightX, startY, titleFont, titleH);
        for (RenderedRow row : block.rows()) {
            y = drawRow(page, row, leftX, rightX, y, bodyFont, bodyLeading);
        }
        return y;
    }

    private double drawSectionTitle(
            SimplePdfWriter.PageCanvas page,
            String title,
            double leftX,
            double rightX,
            double startY,
            double titleFont,
            double titleH
    ) {
        double baseline = startY - titleFont - 1.0;
        page.drawTextLeft(title, leftX + 2.0, baseline, titleFont, true, ACCENT_DARK[0], ACCENT_DARK[1], ACCENT_DARK[2]);
        double lineY = startY - titleH + 1.5;
        page.drawLine(leftX + 2.0, lineY, rightX - 2.0, lineY, 0.45, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);
        return startY - titleH;
    }

    private double drawRow(
            SimplePdfWriter.PageCanvas page,
            RenderedRow row,
            double leftX,
            double rightX,
            double startY,
            double bodyFont,
            double bodyLeading
    ) {
        double y = startY;
        if (row.isSubtotal()) {
            page.drawLine(leftX + 2.0, y - 0.5, rightX - 2.0, y - 0.5, 0.35, RULE_LIGHT[0], RULE_LIGHT[1], RULE_LIGHT[2]);
            y -= 3.0;
        }
        double[] color = row.muted() ? INK_MUTED : INK_DARK;
        for (int i = 0; i < row.lines().size(); i++) {
            double baseline = y - bodyFont - 1.0;
            page.drawTextLeft(row.lines().get(i), leftX + 4.0, baseline, bodyFont, row.bold(), color[0], color[1], color[2]);
            if (i == 0 && row.rightAmount() != null) {
                page.drawTextRight(row.rightAmount(), rightX - 4.0, baseline, bodyFont, row.bold(), INK_DARK[0], INK_DARK[1], INK_DARK[2]);
            }
            y -= bodyLeading;
        }
        return y;
    }

    private static String fmtNum(BigDecimal value) {
        return value.stripTrailingZeros().toPlainString();
    }

    private static String formatMoney(BigDecimal value) {
        return "PHP " + value.toPlainString();
    }

    private record SectionBlock(String title, List<RenderedRow> rows) {
    }

    private record RenderedRow(
            List<String> lines,
            String rightAmount,
            boolean bold,
            boolean muted,
            boolean isSubtotal
    ) {
    }
}
