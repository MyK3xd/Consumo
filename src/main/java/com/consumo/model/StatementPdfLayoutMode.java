package com.consumo.model;

/**
 * Page layout mode used when rendering household statements to A4 portrait PDF.
 */
public enum StatementPdfLayoutMode {
    /**
     * Default compact layout: three equal horizontal panels on one A4 portrait sheet
     * separated by subtle fold guides for folding into thirds.
     */
    COMPACT_THREE_PANEL,

    /**
     * Detailed fallback layout used automatically when any household statement is too long
     * to fit legibly inside a 1/3 A4 horizontal panel without excessive text shrinking or clipping.
     */
    DETAILED_FULL_PAGE
}
