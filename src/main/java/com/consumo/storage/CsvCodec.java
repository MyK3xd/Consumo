package com.consumo.storage;

import java.util.ArrayList;
import java.util.List;

/**
 * RFC 4180 compliant CSV encoder and decoder supporting UTF-8 text,
 * embedded commas, double quotes, and multiline quoted values.
 */
public final class CsvCodec {

    private static final String LINE_SEPARATOR = "\n";

    private CsvCodec() {
    }

    public static String formatDocument(List<String> header, List<List<String>> rows) {
        StringBuilder builder = new StringBuilder();
        builder.append(formatRow(header)).append(LINE_SEPARATOR);
        for (List<String> row : rows) {
            builder.append(formatRow(row)).append(LINE_SEPARATOR);
        }
        return builder.toString();
    }

    public static String formatRow(List<String> fields) {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < fields.size(); i++) {
            if (i > 0) {
                builder.append(',');
            }
            builder.append(escapeField(fields.get(i)));
        }
        return builder.toString();
    }

    public static String escapeField(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\r' || c == '\n') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) {
            return value;
        }
        StringBuilder escaped = new StringBuilder(value.length() + 4);
        escaped.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"') {
                escaped.append("\"\"");
            } else {
                escaped.append(c);
            }
        }
        escaped.append('"');
        return escaped.toString();
    }

    /**
     * Parses a CSV document into rows of fields.
     * Throws {@link StorageException} if quoted fields are malformed or unclosed.
     */
    public static List<List<String>> parseDocument(String rawContent) {
        List<List<String>> records = new ArrayList<>();
        if (rawContent == null || rawContent.isEmpty()) {
            return records;
        }

        String content = rawContent.charAt(0) == '\uFEFF' ? rawContent.substring(1) : rawContent;
        if (content.isEmpty()) {
            return records;
        }

        List<String> currentRow = new ArrayList<>();
        StringBuilder currentField = new StringBuilder();
        boolean inQuotes = false;
        boolean fieldStartedQuoted = false;
        boolean justClosedQuote = false;
        int length = content.length();

        for (int i = 0; i < length; i++) {
            char c = content.charAt(i);

            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < length && content.charAt(i + 1) == '"') {
                        currentField.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                        justClosedQuote = true;
                    }
                } else {
                    currentField.append(c);
                }
            } else {
                if (justClosedQuote) {
                    if (c == ',') {
                        currentRow.add(currentField.toString());
                        currentField.setLength(0);
                        justClosedQuote = false;
                        fieldStartedQuoted = false;
                    } else if (c == '\r' || c == '\n') {
                        if (c == '\r' && i + 1 < length && content.charAt(i + 1) == '\n') {
                            i++;
                        }
                        currentRow.add(currentField.toString());
                        records.add(currentRow);
                        currentRow = new ArrayList<>();
                        currentField.setLength(0);
                        justClosedQuote = false;
                        fieldStartedQuoted = false;
                    } else {
                        throw new StorageException(
                                "Malformed CSV: unexpected character '" + c + "' after closing quote on record "
                                        + (records.size() + 1) + "."
                        );
                    }
                } else if (c == '"' && currentField.isEmpty() && !fieldStartedQuoted) {
                    inQuotes = true;
                    fieldStartedQuoted = true;
                } else if (c == '"') {
                    throw new StorageException(
                            "Malformed CSV: unescaped quote inside unquoted field on record "
                                    + (records.size() + 1) + "."
                    );
                } else if (c == ',') {
                    currentRow.add(currentField.toString());
                    currentField.setLength(0);
                    fieldStartedQuoted = false;
                } else if (c == '\r' || c == '\n') {
                    if (c == '\r' && i + 1 < length && content.charAt(i + 1) == '\n') {
                        i++;
                    }
                    // Skip completely blank trailing lines
                    if (!currentRow.isEmpty() || !currentField.isEmpty() || fieldStartedQuoted) {
                        currentRow.add(currentField.toString());
                        records.add(currentRow);
                        currentRow = new ArrayList<>();
                        currentField.setLength(0);
                        fieldStartedQuoted = false;
                    }
                } else {
                    currentField.append(c);
                }
            }
        }

        if (inQuotes) {
            throw new StorageException(
                    "Malformed CSV: unclosed quoted field starting on record " + (records.size() + 1) + "."
            );
        }

        if (!currentRow.isEmpty() || !currentField.isEmpty() || fieldStartedQuoted) {
            currentRow.add(currentField.toString());
            records.add(currentRow);
        }

        return records;
    }
}
