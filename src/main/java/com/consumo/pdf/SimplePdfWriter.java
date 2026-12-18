package com.consumo.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight, zero-dependency PDF 1.4 writer targeting standard A4 portrait print output
 * using built-in Type 1 Helvetica and Helvetica-Bold fonts with WinAnsiEncoding.
 */
public final class SimplePdfWriter {

    /** A4 portrait width in PostScript points (210 mm). */
    public static final double A4_WIDTH_PT = 595.28;

    /** A4 portrait height in PostScript points (297 mm). */
    public static final double A4_HEIGHT_PT = 841.89;

    // Standard AFM widths (in 1/1000 em) for Helvetica regular (ASCII 32..126)
    private static final int[] HELVETICA_WIDTHS = {
            278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556,
            1015, 667, 667, 722, 722, 667, 611, 778, 722, 278, 500, 667, 556, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278, 278, 278, 469, 556,
            333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556,
            556, 556, 333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584
    };

    // Standard AFM widths (in 1/1000 em) for Helvetica-Bold (ASCII 32..126)
    private static final int[] HELVETICA_BOLD_WIDTHS = {
            278, 333, 474, 556, 556, 889, 722, 238, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 333, 333, 584, 584, 584, 611,
            975, 722, 722, 722, 722, 667, 611, 778, 722, 278, 556, 722, 611, 833, 722, 778,
            667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 333, 278, 333, 584, 556,
            333, 556, 611, 556, 611, 556, 333, 611, 611, 278, 278, 556, 278, 889, 611, 611,
            611, 611, 389, 556, 333, 611, 556, 778, 556, 556, 500, 389, 280, 389, 584
    };

    private final double pageWidth;
    private final double pageHeight;
    private final List<PageCanvas> pages = new ArrayList<>();

    public SimplePdfWriter() {
        this(A4_WIDTH_PT, A4_HEIGHT_PT);
    }

    public SimplePdfWriter(double pageWidth, double pageHeight) {
        this.pageWidth = pageWidth;
        this.pageHeight = pageHeight;
    }

    public PageCanvas newPage() {
        PageCanvas page = new PageCanvas();
        pages.add(page);
        return page;
    }

    public int pageCount() {
        return pages.size();
    }

    /**
     * Measures the rendered width in points of {@code text} in Helvetica or Helvetica-Bold.
     */
    public static double measureTextWidth(String text, double fontSize, boolean bold) {
        if (text == null || text.isEmpty()) {
            return 0.0;
        }
        String normalized = normalizeForPdf(text);
        int[] widths = bold ? HELVETICA_BOLD_WIDTHS : HELVETICA_WIDTHS;
        double sum = 0.0;
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            int w;
            if (ch >= 32 && ch <= 126) {
                w = widths[ch - 32];
            } else if (ch == '\u00B3') {
                w = 333; // superscript 3
            } else if (ch == '\u2022') {
                w = 350; // bullet
            } else if (ch == '\u2013') {
                w = 556; // en-dash
            } else if (ch == '\u2014') {
                w = 1000; // em-dash
            } else {
                w = 556;
            }
            sum += w;
        }
        return (sum / 1000.0) * fontSize;
    }

    /**
     * Word-wraps {@code text} into lines that each fit within {@code maxWidthPt},
     * breaking overlong single tokens cleanly so text never overflows or clips.
     */
    public static List<String> wrapText(String text, double maxWidthPt, double fontSize, boolean bold) {
        if (text == null || text.isBlank()) {
            return List.of("");
        }
        String normalized = normalizeForPdf(text.trim());
        if (measureTextWidth(normalized, fontSize, bold) <= maxWidthPt) {
            return List.of(normalized);
        }

        List<String> lines = new ArrayList<>();
        String[] words = normalized.split("\\s+");
        StringBuilder current = new StringBuilder();

        for (String word : words) {
            if (current.isEmpty()) {
                if (measureTextWidth(word, fontSize, bold) <= maxWidthPt) {
                    current.append(word);
                } else {
                    appendBrokenWord(lines, current, word, maxWidthPt, fontSize, bold);
                }
            } else {
                String candidate = current + " " + word;
                if (measureTextWidth(candidate, fontSize, bold) <= maxWidthPt) {
                    current.append(' ').append(word);
                } else {
                    lines.add(current.toString());
                    current.setLength(0);
                    if (measureTextWidth(word, fontSize, bold) <= maxWidthPt) {
                        current.append(word);
                    } else {
                        appendBrokenWord(lines, current, word, maxWidthPt, fontSize, bold);
                    }
                }
            }
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines.isEmpty() ? List.of("") : lines;
    }

    private static void appendBrokenWord(
            List<String> lines,
            StringBuilder current,
            String word,
            double maxWidthPt,
            double fontSize,
            boolean bold
    ) {
        for (int i = 0; i < word.length(); i++) {
            char ch = word.charAt(i);
            String candidate = current.toString() + ch;
            if (!current.isEmpty() && measureTextWidth(candidate, fontSize, bold) > maxWidthPt) {
                lines.add(current.toString());
                current.setLength(0);
            }
            current.append(ch);
        }
    }

    /**
     * Normalizes Unicode text to clean WinAnsi-compatible characters so every PDF viewer
     * and printer renders crisp glyphs with no missing-glyph boxes.
     */
    static String normalizeForPdf(String input) {
        if (input == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(input.length() + 8);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '\u20B1' -> out.append("PHP "); // Philippine Peso sign
                case '\u2192' -> out.append("->");   // Right arrow
                case '\u2212' -> out.append('-');    // Mathematical minus
                case '\u2018', '\u2019' -> out.append('\'');
                case '\u201C', '\u201D' -> out.append('"');
                case '\u00A0' -> out.append(' ');    // Non-breaking space
                case '\r', '\n', '\t' -> out.append(' ');
                default -> {
                    if ((c >= 32 && c <= 126) || (c >= 160 && c <= 255)
                            || c == '\u2022' || c == '\u2013' || c == '\u2014') {
                        out.append(c);
                    } else {
                        out.append('?');
                    }
                }
            }
        }
        return out.toString();
    }

    /**
     * Serializes the PDF document to spec-compliant PDF 1.4 bytes.
     */
    public byte[] toPdfBytes() {
        if (pages.isEmpty()) {
            throw new IllegalStateException("PDF document must contain at least one page.");
        }

        // Object numbering:
        // 1: Catalog
        // 2: Pages
        // 3: Font /F1 (Helvetica)
        // 4: Font /F2 (Helvetica-Bold)
        // For page i (0-based):
        //   pageObjId    = 5 + (i * 2)
        //   contentObjId = 6 + (i * 2)
        int totalObjects = 4 + (pages.size() * 2);
        List<byte[]> objects = new ArrayList<>(totalObjects);

        // 1: Catalog
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));

        // 2: Pages
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) {
            int pageObjId = 5 + (i * 2);
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(pageObjId).append(" 0 R");
        }
        objects.add(ascii("<< /Type /Pages /Kids [" + kids + "] /Count " + pages.size() + " >>"));

        // 3 & 4: Standard Type 1 Fonts with WinAnsiEncoding
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>"));
        objects.add(ascii("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>"));

        // Pages & Content streams
        String mediaBox = String.format(Locale.US, "[0 0 %.2f %.2f]", pageWidth, pageHeight);
        for (int i = 0; i < pages.size(); i++) {
            int contentObjId = 6 + (i * 2);
            objects.add(ascii(
                    "<< /Type /Page /Parent 2 0 R /MediaBox " + mediaBox
                            + " /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >>"
                            + " /Contents " + contentObjId + " 0 R >>"
            ));

            byte[] streamBytes = pages.get(i).toStreamBytes();
            ByteArrayOutputStream contentObj = new ByteArrayOutputStream(streamBytes.length + 64);
            try {
                contentObj.write(ascii("<< /Length " + streamBytes.length + " >>\nstream\n"));
                contentObj.write(streamBytes);
                contentObj.write(ascii("\nendstream"));
            } catch (IOException impossible) {
                throw new IllegalStateException(impossible);
            }
            objects.add(contentObj.toByteArray());
        }

        ByteArrayOutputStream pdf = new ByteArrayOutputStream(8192);
        try {
            // PDF 1.4 header + binary comment marker
            pdf.write(ascii("%PDF-1.4\n"));
            pdf.write(new byte[]{'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});

            int[] offsets = new int[totalObjects + 1];
            for (int objNum = 1; objNum <= totalObjects; objNum++) {
                offsets[objNum] = pdf.size();
                pdf.write(ascii(objNum + " 0 obj\n"));
                pdf.write(objects.get(objNum - 1));
                pdf.write(ascii("\nendobj\n"));
            }

            int xrefOffset = pdf.size();
            pdf.write(ascii("xref\n"));
            pdf.write(ascii("0 " + (totalObjects + 1) + "\n"));
            pdf.write(ascii("0000000000 65535 f \n"));
            for (int objNum = 1; objNum <= totalObjects; objNum++) {
                pdf.write(ascii(String.format(Locale.US, "%010d 00000 n \n", offsets[objNum])));
            }

            pdf.write(ascii("trailer\n"));
            pdf.write(ascii("<< /Size " + (totalObjects + 1) + " /Root 1 0 R >>\n"));
            pdf.write(ascii("startxref\n"));
            pdf.write(ascii(xrefOffset + "\n"));
            pdf.write(ascii("%%EOF\n"));
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }

        return pdf.toByteArray();
    }

    private static byte[] ascii(String s) {
        return s.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Drawing surface for a single PDF page using standard bottom-left origin coordinates (in points).
     */
    public static final class PageCanvas {

        private final ByteArrayOutputStream out = new ByteArrayOutputStream(2048);

        public void drawRectFilled(double x, double y, double width, double height, double r, double g, double b) {
            appendAscii(String.format(
                    Locale.US,
                    "q %.3f %.3f %.3f rg %.2f %.2f %.2f %.2f re f Q\n",
                    r, g, b, x, y, width, height
            ));
        }

        public void drawRectStroked(
                double x,
                double y,
                double width,
                double height,
                double lineWidth,
                double r,
                double g,
                double b
        ) {
            appendAscii(String.format(
                    Locale.US,
                    "q %.2f w %.3f %.3f %.3f RG %.2f %.2f %.2f %.2f re S Q\n",
                    lineWidth, r, g, b, x, y, width, height
            ));
        }

        public void drawLine(
                double x1,
                double y1,
                double x2,
                double y2,
                double lineWidth,
                double r,
                double g,
                double b
        ) {
            appendAscii(String.format(
                    Locale.US,
                    "q %.2f w %.3f %.3f %.3f RG %.2f %.2f m %.2f %.2f l S Q\n",
                    lineWidth, r, g, b, x1, y1, x2, y2
            ));
        }

        public void drawDashedLine(
                double x1,
                double y1,
                double x2,
                double y2,
                double lineWidth,
                double dashOn,
                double dashOff,
                double r,
                double g,
                double b
        ) {
            appendAscii(String.format(
                    Locale.US,
                    "q %.2f w [%.2f %.2f] 0 d %.3f %.3f %.3f RG %.2f %.2f m %.2f %.2f l S Q\n",
                    lineWidth, dashOn, dashOff, r, g, b, x1, y1, x2, y2
            ));
        }

        public void drawTextLeft(
                String text,
                double x,
                double baselineY,
                double fontSize,
                boolean bold,
                double r,
                double g,
                double b
        ) {
            drawTextInternal(text, x, baselineY, fontSize, bold, r, g, b);
        }

        public void drawTextRight(
                String text,
                double rightX,
                double baselineY,
                double fontSize,
                boolean bold,
                double r,
                double g,
                double b
        ) {
            double width = measureTextWidth(text, fontSize, bold);
            drawTextInternal(text, rightX - width, baselineY, fontSize, bold, r, g, b);
        }

        public void drawTextCentered(
                String text,
                double centerX,
                double baselineY,
                double fontSize,
                boolean bold,
                double r,
                double g,
                double b
        ) {
            double width = measureTextWidth(text, fontSize, bold);
            drawTextInternal(text, centerX - (width / 2.0), baselineY, fontSize, bold, r, g, b);
        }

        private void drawTextInternal(
                String text,
                double x,
                double baselineY,
                double fontSize,
                boolean bold,
                double r,
                double g,
                double b
        ) {
            String fontKey = bold ? "/F2" : "/F1";
            appendAscii(String.format(
                    Locale.US,
                    "BT %.3f %.3f %.3f rg %s %.2f Tf 1 0 0 1 %.2f %.2f Tm (",
                    r, g, b, fontKey, fontSize, x, baselineY
            ));
            writeWinAnsiEscaped(normalizeForPdf(text));
            appendAscii(") Tj ET\n");
        }

        private void writeWinAnsiEscaped(String text) {
            for (int i = 0; i < text.length(); i++) {
                char ch = text.charAt(i);
                int byteVal;
                if (ch == '\u2022') {
                    byteVal = 0x95;
                } else if (ch == '\u2013') {
                    byteVal = 0x96;
                } else if (ch == '\u2014') {
                    byteVal = 0x97;
                } else if (ch <= 255) {
                    byteVal = ch;
                } else {
                    byteVal = '?';
                }

                if (byteVal == '(' || byteVal == ')' || byteVal == '\\') {
                    out.write('\\');
                    out.write(byteVal);
                } else if (byteVal >= 32 && byteVal <= 126) {
                    out.write(byteVal);
                } else {
                    // Octal escape for WinAnsi high bytes (e.g., 0xB3 for superscript 3, 0x95 for bullet)
                    String oct = String.format(Locale.US, "\\%03o", byteVal);
                    appendAscii(oct);
                }
            }
        }

        private void appendAscii(String s) {
            byte[] bytes = s.getBytes(StandardCharsets.US_ASCII);
            out.write(bytes, 0, bytes.length);
        }

        byte[] toStreamBytes() {
            return out.toByteArray();
        }
    }
}
