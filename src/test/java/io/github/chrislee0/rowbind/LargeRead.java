package io.github.chrislee0.rowbind;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Standalone constrained-heap regression, no dependencies or prebuilt fixtures. */
public final class LargeRead {
    public static class Item {
        int id;
        String name;
    }

    public static void main(String[] args) throws Exception {
        int n = args.length == 0 ? 1000000 : Integer.parseInt(args[0]);
        if (n < 1 || n == Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid row count");
        int excelRows = Math.min(n, 1048575);
        Path csv = Files.createTempFile("large-", ".csv");
        Path book = Files.createTempFile("large-", ".xlsx");
        Path binary = Files.createTempFile("large-", ".xlsb");
        try {
            try (BufferedWriter out = Files.newBufferedWriter(csv, StandardCharsets.UTF_8)) {
                out.write("id,name\n");
                for (int i = 1; i <= n; i++) out.write(i + ",名字-" + i + "\n");
            }
            verify(csv, n);
            Fixtures.workbook(book, excelRows, false);
            verify(book, excelRows);
            BinaryFixtures.workbook(binary, excelRows, false);
            verify(binary, excelRows);
        } finally {
            Files.deleteIfExists(csv);
            Files.deleteIfExists(book);
            Files.deleteIfExists(binary);
        }
    }

    private static void verify(Path file, int n) throws Exception {
        int[] seen = {0};
        long start = System.nanoTime();
        long count = RowBind.read(file, Item.class).forEachBatch(5000, batch -> {
            for (Item item : batch) {
                if (item.id != ++seen[0] || !("名字-" + item.id).equals(item.name)) throw new AssertionError(item.id);
            }
            return true;
        });
        if (count != n || seen[0] != n) throw new AssertionError(count);
        System.out.printf("%s: %,d rows verified in %.2f s%n", file.getFileName(), n, (System.nanoTime() - start) / 1e9);
    }
}
