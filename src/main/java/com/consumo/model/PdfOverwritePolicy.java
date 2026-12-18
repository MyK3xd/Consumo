package com.consumo.model;

/**
 * Policy controlling behavior when the target PDF file path already exists.
 */
public enum PdfOverwritePolicy {
    /**
     * Abort and report the conflict so the user can choose how to proceed.
     */
    FAIL_IF_EXISTS,

    /**
     * Replace the existing PDF file atomically after explicit user confirmation.
     */
    REPLACE_EXISTING,

    /**
     * Preserve the existing PDF file and generate a distinct filename such as {@code name (2).pdf}.
     */
    CREATE_DISTINCT_FILENAME
}
