package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static io.github.chrislee0.rowbind.RowBind.Duplicate.*;

public final class RowBindTest {
    static class Base { long id; }
    static class Item extends Base {
        private String name = "default";
        LocalDateTime date;
        boolean active;
    }

    private static int checks;

    public static void main(String[] args) throws Exception {
        Path csv = Files.createTempFile("rows-", ".csv");
        Path xlsx = Files.createTempFile("rows-", ".xlsx");
        try {
            csvRecords(csv);
            mappings(csv);
            batches(csv);
            excel(xlsx);
            System.out.println(checks + " checks passed");
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(xlsx);
        }
    }

    private static void csvRecords(Path file) throws Exception {
        RowBind<Item> reader = RowBind.read(file, Item.class);
        write(file, "\ufeffID,Name,date,active\r\n1,\"a,\"\"b\"\"\r\nc\",2026-12-01,true\r\n"
                + ",,,\r\n2,,,\r3,last,,0");
        List<Item> rows = reader.readAll();
        eq(3, rows.size());
        eq("a,\"b\"\r\nc", rows.get(0).name);
        eq(true, rows.get(0).active);
        eq(LocalDateTime.of(2026, 12, 1, 0, 0), rows.get(0).date);
        eq("default", rows.get(1).name);
        eq("last", rows.get(2).name);
        eq(3L, rows.get(2).id);

        char[] letters = new char[70000];
        Arrays.fill(letters, 'a');
        String longName = new String(letters);
        write(file, "name\n\"" + longName + "\"\"x\"");
        eq(longName + "\"x", reader.readAll().get(0).name);
        write(file, "id\n1\n2\n\"unfinished");
        eq(1, reader.read(1).size());
        eq(1L, reader.forEach(i -> false));
        eq(2L, reader.forEachBatch(2, batch -> false));
        expect(IOException.class, reader::readAll, "record 4");
        write(file, "id,name\n1,hello\nnot-number,bye");
        eq(1L, reader.forEach(i -> false));
        expect(IllegalArgumentException.class, reader::readAll, "Row 3, column 1, field id");
        write(file, "id\n");
        eq(0, reader.readAll().size());
        eq(0, reader.read(0).size());
        expect(IllegalStateException.class, () -> reader.sheet(0), "CSV");
        expect(IllegalArgumentException.class, () -> reader.read(-1), "Negative");
        Charset gbk = Charset.forName("GBK");
        Files.write(file, "标题\nname\n广州".getBytes(gbk));
        eq("广州", reader.charset(gbk).headerRow(2).readAll().get(0).name);
    }

    private static void mappings(Path file) throws Exception {
        write(file, "fallback,FALLBACK,\"User \nName (EN)\",ID\nwrong,wrong2,right,3");
        RowBind<Item> reader = RowBind.read(file, Item.class)
                .ignoreWhitespace(true).mapPrefix("name", "missing", "user name", "fallback");
        eq("right", reader.readAll().get(0).name);
        eq("right", reader.readAll().get(0).name);
        eq("wrong", reader.caseSensitive(true).readAll().get(0).name);
        reader.caseSensitive(false).ignoreWhitespace(false);
        expect(IllegalArgumentException.class, reader::readAll, "columns 1 and 2");
        eq("wrong2", reader.duplicates(LAST).readAll().get(0).name);
        eq("wrong", reader.map("name", FIRST, "fallback").readAll().get(0).name);
        eq("wrong2", reader.map("name", LAST, "fallback").readAll().get(0).name);
        expect(IllegalArgumentException.class, () -> reader.map("xyz", "header"), "Unknown");
        expect(IllegalArgumentException.class, () -> reader.map("name", "absent").readAll(), "No header");

        write(file, "id,ID,name\n2,3,first");
        RowBind<Item> auto = RowBind.read(file, Item.class);
        expect(IllegalArgumentException.class, auto::readAll, "Ambiguous");
        eq(2L, auto.caseSensitive(true).readAll().get(0).id);
        eq(3L, auto.caseSensitive(false).duplicates(LAST).readAll().get(0).id);
        write(file, "ID no,NAME label\n5,next");
        eq(5L, auto.prefix(true).readAll().get(0).id);
        write(file, "n a m e,Name\nA,B");
        expect(IllegalArgumentException.class, () -> auto.ignoreWhitespace(true).duplicates(ERROR).readAll(), "Ambiguous");
        write(file, "old,new\nA,");
        eq("default", auto.map("name", "new", "old").readAll().get(0).name);
    }

    private static void batches(Path file) throws Exception {
        write(file, "id\n1\n2\n3\n4\n5\n6\n");
        RowBind<Item> reader = RowBind.read(file, Item.class).batchSize(2);
        List<List<Item>> batches = new ArrayList<>();
        eq(5L, reader.limit(5).forEachBatch(batches::add));
        eq(3, batches.size());
        eq(2, batches.get(0).size());
        eq(1L, batches.get(0).get(0).id);
        eq(5L, batches.get(2).get(0).id);
        eq(1, batches.get(2).size());
        eq(4L, reader.forEachBatch(batch -> batch.get(0).id < 3));
        eq(3L, reader.forEach(i -> i.id != 3));
        eq(2, reader.read(2).size());
        eq(5, reader.readAll().size());
        eq(0L, reader.limit(0).forEach(i -> { throw new AssertionError(); }));
        expect(IllegalArgumentException.class, () -> reader.batchSize(0), "positive");
    }

    private static void excel(Path file) throws Exception {
        Fixtures.workbook(file, 12000, false);
        RowBind<Item> r = RowBind.read(file, Item.class);
        eq(12000L, r.forEachBatch(5000, b -> true));
        eq(5000L, r.forEachBatch(5000, b -> false));
        eq("名字-1", r.sheet("Users").read(1).get(0).name);
        List<Item> items = r.sheet(1).read(4);
        eq(7L, items.get(0).id);
        eq(LocalDateTime.of(1900, 3, 1, 12, 0), items.get(0).date);
        eq("名字-12000", items.get(0).name);
        eq("名字-1", items.get(1).name);
        eq("名字-11999", items.get(2).name);
        eq("A&\rB", items.get(3).name);
        eq(1L, r.sheet("明细").forEach(i -> false));
        eq(4L, r.forEachBatch(2, b -> b.get(0).name.equals("名字-12000")));
        // The deliberately broken fifth record must only fail a full scan.
        expect(IOException.class, r::readAll, "Missing shared string");
        expect(IllegalStateException.class, () -> r.forEach(i -> { throw new IllegalStateException("callback"); }), "callback");
        eq(2L, r.sheet(0).read(2).get(1).id);
        expect(IllegalArgumentException.class, () -> r.sheet("absent").readAll(), "Worksheet");
        expect(IllegalArgumentException.class, () -> r.sheet(2).readAll(), "Worksheet");
        Fixtures.workbook(file, 10, true);
        eq(LocalDateTime.of(1904, 3, 2, 12, 0), r.sheet(1).read(1).get(0).date);
        eq("_x0041_", Xml.unescape("_x005F_x0041_"));
    }

    private static void write(Path file, String text) throws IOException {
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private interface Attempt { void run() throws Exception; }

    private static void expect(Class<? extends Exception> type, Attempt action, String contains) throws Exception {
        try {
            action.run();
        } catch (Exception e) {
            if (!type.isInstance(e) || !e.getMessage().contains(contains)) throw e;
            checks++;
            return;
        }
        throw new AssertionError("Expected " + type.getSimpleName() + " containing " + contains);
    }

    private static void eq(Object expected, Object actual) {
        if (!Objects.equals(expected, actual)) throw new AssertionError(expected + " != " + actual);
        checks++;
    }
}
