package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;

final class Xlsx {
    private final ZipFile zip;
    private final XMLInputFactory factory = Xml.factory();
    private final Map<String, String> worksheets = new HashMap<>();
    private String strings;
    private boolean date1904;

    private Xlsx(ZipFile zip) {
        this.zip = zip;
    }

    static void read(Path path, int index, String name, RowBind.Rows sink) throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            Xlsx book = new Xlsx(zip);
            String workbook = book.workbookPath();
            book.relationships(workbook);
            String sheet = book.select(workbook, index, name);
            try (Xml xml = new Xml(zip, sheet, book.factory);
                 SharedStrings table = new SharedStrings(zip, book.strings, book.factory)) {
                book.rows(xml, table, sink);
            }
        } catch (XMLStreamException e) {
            throw new IOException("Invalid XLSX XML in " + path + ": " + e.getMessage(), e);
        }
    }

    private String workbookPath() throws IOException, XMLStreamException {
        try (Xml xml = new Xml(zip, "_rels/.rels", factory)) {
            while (xml.next()) {
                if (xml.start("Relationship") && xml.required("Type").endsWith("/officeDocument")) {
                    return target("", xml);
                }
            }
        }
        throw new IOException("Missing workbook relationship");
    }

    private void relationships(String book) throws IOException, XMLStreamException {
        int slash = book.lastIndexOf('/') + 1;
        String rels = book.substring(0, slash) + "_rels/" + book.substring(slash) + ".rels";
        try (Xml xml = new Xml(zip, rels, factory)) {
            while (xml.next()) {
                if (!xml.start("Relationship")) continue;
                String type = xml.required("Type");
                if (type.endsWith("/worksheet")) worksheets.put(xml.required("Id"), target(book, xml));
                if (type.endsWith("/sharedStrings")) strings = target(book, xml);
            }
        }
    }

    private static String target(String base, Xml xml) throws IOException {
        if ("External".equalsIgnoreCase(xml.attr("TargetMode"))) throw new IOException("External XLSX part");
        String path = xml.required("Target").replace(" ", "%20");
        try {
            URI resolved = URI.create("/" + base.replace(" ", "%20")).resolve(path).normalize();
            if (resolved.isAbsolute() || resolved.getAuthority() != null || resolved.getPath().startsWith("/../")) {
                throw new IOException("Invalid XLSX relationship target");
            }
            return resolved.getPath().substring(1);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid XLSX relationship", e);
        }
    }

    private String select(String workbook, int wanted, String name) throws IOException, XMLStreamException {
        int index = 0;
        try (Xml xml = new Xml(zip, workbook, factory)) {
            while (xml.next()) {
                if (xml.start("workbookPr")) {
                    String flag = xml.attr("date1904");
                    date1904 = "1".equals(flag) || "true".equalsIgnoreCase(flag);
                }
                if (!xml.start("sheet")) continue;
                String part = worksheets.get(xml.required("id"));
                if (part == null) continue; // e.g. chartsheet
                if (name == null ? index == wanted : name.equals(Xml.unescape(xml.required("name")))) {
                    return part;
                }
                index++;
            }
        }
        throw new IllegalArgumentException("Worksheet not found: " + (name == null ? wanted : name));
    }

    private void rows(Xml xml, SharedStrings table, RowBind.Rows sink) throws IOException, XMLStreamException {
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
                cells.add(cell(xml, table));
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

    private String cell(Xml xml, SharedStrings table) throws IOException, XMLStreamException {
        String type = xml.attr("t");
        String value = "";
        while (xml.next() && !xml.end("c")) {
            if (xml.start("is")) value = xml.richText("is");
            if (xml.start("v")) value = xml.reader.getElementText();
        }
        if (value.isEmpty()) return "";
        if ("s".equals(type)) return table.get(Integer.parseInt(value.trim()));
        if ("str".equals(type)) return Xml.unescape(value);
        return value;
    }
}
