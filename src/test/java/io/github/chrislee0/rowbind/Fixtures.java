package io.github.chrislee0.rowbind;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class Fixtures {
    private static final String SHEET_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main";
    private static final String REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    static final String RELS = "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">";
    private static final String OPEN = "<worksheet xmlns=\"" + SHEET_NS + "\"><sheetData>";
    private static final String END = "</sheetData></worksheet>";

    private Fixtures() {}

    static String rel(String id, String type, String target) {
        return "<Relationship Id=\"" + id + "\" Type=\"" + REL_NS + "/" + type + "\" Target=\"" + target + "\"/>";
    }

    static void part(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    // Use nonsequential IDs, relative and absolute targets, and different column orders.
    static void workbook(Path file, int n, boolean date1904) throws IOException {
        workbook(file, n, date1904, "<c r=\"AA4\"><f>6+1</f><v>7.0</v></c>");
    }

    static void workbook(Path file, int n, boolean date1904, String formula) throws IOException {
        workbook(file, n, date1904, formula, 0);
    }

    static void workbook(Path file, int n, boolean date1904, String formula, int extra) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(file))) {
            String mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.";
            part(zip, "[Content_Types].xml", "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"" + mime + "sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/a.xml\" ContentType=\"" + mime + "worksheet+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/b.xml\" ContentType=\"" + mime + "worksheet+xml\"/>"
                    + "<Override PartName=\"/xl/sharedStrings.xml\" ContentType=\"" + mime + "sharedStrings+xml\"/></Types>");
            part(zip, "_rels/.rels", RELS + rel("book", "officeDocument", "xl/workbook.xml") + "</Relationships>");
            part(zip, "xl/workbook.xml", "<workbook xmlns=\"" + SHEET_NS + "\" xmlns:r=\"" + REL_NS + "\">"
                    + "<workbookPr date1904=\"" + date1904 + "\"/><sheets>"
                    + "<sheet name=\"Users\" sheetId=\"7\" r:id=\"two\"/>"
                    + "<sheet name=\"明细\" sheetId=\"1\" r:id=\"one\"/></sheets></workbook>");
            part(zip, "xl/_rels/workbook.xml.rels", RELS + rel("one", "worksheet", "/xl/worksheets/a.xml")
                    + rel("strings", "sharedStrings", "sharedStrings.xml")
                    + rel("two", "worksheet", "worksheets/b.xml") + "</Relationships>");
            part(zip, "xl/worksheets/a.xml", OPEN
                    + "<row><c t=\"inlineStr\"><is><t>name</t></is></c><c r=\"AA1\" t=\"inlineStr\"><is><t>ID</t></is></c>"
                    + "<c t=\"inlineStr\"><is><t>date</t></is></c></row>"
                    + "<row r=\"4\"><c t=\"s\"><v>" + (n + 1) + "</v></c>"
                    + formula + "<c r=\"AB4\"><v>61.5</v></c></row>"
                    + "<row><c t=\"s\"><v>2</v></c></row>"
                    + "<row><c t=\"s\"><v>" + n + "</v></c></row>"
                    + "<row><c t=\"inlineStr\"><is><r><t>A&amp;</t></r><rPh><t>skip</t></rPh>"
                    + "<r><t>_x000D_B</t></r></is></c></row>"
                    + "<row><c t=\"s\"><v>" + (n + 2) + "</v></c></row>" + END);
            Writer out = new BufferedWriter(new OutputStreamWriter(zip, StandardCharsets.UTF_8));
            zip.putNextEntry(new ZipEntry("xl/sharedStrings.xml"));
            out.write("<sst xmlns=\"" + SHEET_NS + "\"><si><t>id</t></si><si><r><t>Na</t></r><r><t>me</t></r></si>");
            for (int i = 1; i <= n; i++) out.write("<si><t>名字-" + i + "</t></si>");
            out.write("</sst>");
            out.flush();
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("xl/worksheets/b.xml"));
            out.write(OPEN + "<row><c t=\"s\"><v>0</v></c><c t=\"s\"><v>1</v></c>");
            for (int j = 1; j <= extra; j++) out.write("<c t=\"inlineStr\"><is><t>c" + j + "</t></is></c>");
            out.write("</row>");
            for (int i = 1; i <= n; i++) {
                out.write("<row><c><v>" + i + "</v></c><c t=\"s\"><v>" + (i + 1) + "</v></c>");
                for (int j = 1; j <= extra; j++) {
                    if (j % 2 == 0) out.write("<c><v>" + (i + j) + "</v></c>");
                    else out.write("<c t=\"inlineStr\"><is><t>application-" + (i + j) + "</t></is></c>");
                }
                out.write("</row>");
            }
            out.write(END);
            out.flush();
            zip.closeEntry();
        }
    }
}
