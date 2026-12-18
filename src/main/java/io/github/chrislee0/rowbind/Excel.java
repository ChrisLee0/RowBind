package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;

/** Shared OPC package traversal, worksheet selection and formula policy. */
abstract class Excel {
    final ZipFile zip;
    final XMLInputFactory factory = Xml.factory();
    private final Map<String, String> worksheets = new HashMap<>();
    private String strings;
    private int wanted;
    private String wantedName;
    private String selected;
    private String sheetName;
    boolean date1904;
    private boolean allowFormulas;

    Excel(ZipFile zip) {
        this.zip = zip;
    }

    static void read(Path path, int index, String name, boolean allowFormulas, RowBind.Rows sink)
            throws IOException {
        try (ZipFile zip = new ZipFile(path.toFile())) {
            boolean binary = path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".xlsb");
            Excel book = binary ? new Xlsb(zip) : new Xlsx(zip);
            book.wanted = index;
            book.wantedName = name;
            book.allowFormulas = allowFormulas;
            String workbook = book.workbookPath();
            book.relationships(workbook);
            book.select(workbook);
            if (book.selected == null) {
                throw new IllegalArgumentException("Worksheet not found: " + (name == null ? index : name));
            }
            try (SharedStrings table = new SharedStrings(zip, book.strings, book.factory, binary)) {
                book.rows(book.selected, table, sink);
            }
        } catch (XMLStreamException e) {
            throw new IOException("Invalid XML in " + path + ": " + e.getMessage(), e);
        }
    }

    abstract void select(String workbook) throws IOException, XMLStreamException;

    abstract void rows(String path, SharedStrings table, RowBind.Rows sink) throws IOException, XMLStreamException;

    final boolean selectSheet(String id, String name) {
        String part = worksheets.get(id);
        if (part == null) return false;
        if (wantedName == null ? wanted-- != 0 : !wantedName.equals(name)) return false;
        selected = part;
        sheetName = name;
        return true;
    }

    final void checkFormula(long row, int column) throws IOException {
        if (!allowFormulas) throw formulaError(row, column, "disabled; use allowFormulas(true) to read cached results");
    }

    final IOException formulaError(long row, int column, String reason) {
        StringBuilder letters = new StringBuilder();
        for (int i = column + 1; i > 0; i = (i - 1) / 26) letters.append((char) ('A' + (i - 1) % 26));
        return new IOException("Formula at " + sheetName + "!" + letters.reverse() + row + ": " + reason);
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
        if ("External".equalsIgnoreCase(xml.attr("TargetMode"))) throw new IOException("External Excel part");
        String path = xml.required("Target").replace(" ", "%20");
        try {
            URI resolved = URI.create("/" + base.replace(" ", "%20")).resolve(path).normalize();
            if (resolved.isAbsolute() || resolved.getAuthority() != null || resolved.getPath().startsWith("/../")) {
                throw new IOException("Invalid Excel relationship target");
            }
            return resolved.getPath().substring(1);
        } catch (IllegalArgumentException e) {
            throw new IOException("Invalid Excel relationship", e);
        }
    }
}
