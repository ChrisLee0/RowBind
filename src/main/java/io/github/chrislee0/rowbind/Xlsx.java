package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLStreamException;

final class Xlsx extends Excel {
    Xlsx(ZipFile zip) {
        super(zip);
    }

    @Override void select(String workbook) throws IOException, XMLStreamException {
        try (Xml xml = new Xml(zip, workbook, factory)) {
            while (xml.next()) {
                if (xml.start("workbookPr")) {
                    String flag = xml.attr("date1904");
                    date1904 = "1".equals(flag) || "true".equalsIgnoreCase(flag);
                }
                if (xml.start("sheet") && selectSheet(xml.required("id"), Xml.unescape(xml.required("name")))) return;
            }
        }
    }

    @Override void rows(String path, SharedStrings table, RowBind.Rows sink) throws IOException, XMLStreamException {
        try (Xml xml = new Xml(zip, path, factory)) {
            readRows(xml, table, sink);
        }
    }

    private void readRows(Xml xml, SharedStrings table, RowBind.Rows sink) throws IOException, XMLStreamException {
        List<String> cells = new ArrayList<>();
        long number = 0;
        boolean inData = false;
        while (xml.next()) {
            if (xml.start("sheetData")) inData = true;
            if (xml.end("sheetData")) return;
            if (!inData || !xml.start("row")) continue;
            String row = xml.attr("r");
            long next = row == null ? number + 1 : Long.parseLong(row);
            if (next <= number) throw new IOException("Unordered worksheet row " + next);
            number = next;
            cells.clear();
            while (xml.next() && !xml.end("row")) {
                if (!xml.start("c")) continue;
                String ref = xml.attr("r");
                int col = ref == null ? cells.size() : column(ref);
                if (col < cells.size() || col >= 16384) throw new IOException("Invalid cell position: " + ref);
                while (cells.size() < col) cells.add("");
                cells.add(cell(xml, table, number, col));
            }
            if (!sink.accept(number, cells, date1904)) return;
        }
    }

    private static int column(String ref) throws IOException {
        int number = 0;
        for (int i = 0; i < ref.length(); i++) {
            char ch = ref.charAt(i);
            if (ch < 'A' || ch > 'Z') break;
            if (i >= 3) throw new IOException("Invalid column: " + ref);
            number = number * 26 + ch - 'A' + 1;
        }
        return number - 1;
    }

    private String cell(Xml xml, SharedStrings table, long row, int col) throws IOException, XMLStreamException {
        String type = xml.attr("t");
        String value = null;
        boolean formula = false;
        while (xml.next() && !xml.end("c")) {
            if (xml.start("f")) {
                checkFormula(row, col);
                formula = true;
            } else if (xml.start("is")) {
                value = xml.richText("is");
            } else if (xml.start("v")) {
                value = xml.reader.getElementText();
            }
        }
        if (formula) validateResult(row, col, type, value);
        if (value == null || value.isEmpty()) return "";
        if ("s".equals(type)) {
            try {
                return table.get(Integer.parseInt(value.trim()));
            } catch (NumberFormatException | IOException e) {
                if (formula) throw formulaError(row, col, "invalid shared string result");
                throw e;
            }
        }
        if ("str".equals(type)) return Xml.unescape(value);
        return value;
    }

    private void validateResult(long row, int col, String type, String value) throws IOException {
        if ("e".equals(type)) throw formulaError(row, col, "Excel error " + value);
        if (value == null) throw formulaError(row, col, "missing cached result");
        // A formula returning the empty string is distinct from a missing result.
        if ("str".equals(type) || "inlineStr".equals(type)) return;
        String text = value.trim();
        if (text.isEmpty()) throw formulaError(row, col, "missing cached result");
        if ("s".equals(type)) return; // resolved by the shared string table
        try {
            if (type == null || "n".equals(type)) {
                if (Double.isFinite(new BigDecimal(text).doubleValue())) return;
            } else if ("b".equals(type)) {
                if ("1".equals(text) || "0".equals(text) || "true".equals(text) || "false".equals(text)) return;
            } else if ("d".equals(type)) {
                if (text.contains("T")) DateTimeFormatter.ISO_DATE_TIME.parse(text);
                else LocalDate.parse(text);
                return;
            }
        } catch (NumberFormatException | DateTimeParseException e) {
            // Report the worksheet location below, even for unmapped cells.
        }
        throw formulaError(row, col, "invalid cached result");
    }
}
