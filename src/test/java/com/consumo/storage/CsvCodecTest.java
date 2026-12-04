package com.consumo.storage;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CsvCodecTest {

    @Test
    void roundTripHandlesCommasQuotesNewlinesAndUtf8() {
        List<String> header = List.of("id", "name", "notes");
        List<List<String>> rows = List.of(
                List.of("C001", "Dela Cruz, María \"Mar\"", "Unit 2A\n2nd Floor"),
                List.of("C002", "Santos Household", "")
        );

        String csv = CsvCodec.formatDocument(header, rows);
        List<List<String>> parsed = CsvCodec.parseDocument(csv);

        assertEquals(3, parsed.size());
        assertEquals(header, parsed.get(0));
        assertEquals(rows.get(0), parsed.get(1));
        assertEquals(rows.get(1), parsed.get(2));
    }

    @Test
    void stripsUtf8BomWhenParsing() {
        String withBom = "\uFEFFcol1,col2\nval1,val2\n";
        List<List<String>> parsed = CsvCodec.parseDocument(withBom);

        assertEquals(List.of(List.of("col1", "col2"), List.of("val1", "val2")), parsed);
    }

    @Test
    void rejectsUnclosedQuotedField() {
        String malformed = "col1,col2\n\"unclosed,val2\n";
        assertThrows(StorageException.class, () -> CsvCodec.parseDocument(malformed));
    }
}
