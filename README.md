# RowBind

[简体中文](README.zh-CN.md)

Read CSV and XLSX files into Java objects using the same API. Java 8+, no third-party dependencies. The CSV parser reads logical records across character buffers. The XLSX reader opens individual ZIP entries and uses the JDK's StAX parser.

## Start here

Build with `mvn package`, or copy the Java sources under `src/main/java` into your project. Use a regular class with a no-argument constructor and writable fields.

```java
import io.github.chrislee0.rowbind.RowBind;
import io.github.chrislee0.rowbind.RowBind.Duplicate;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

class ImportUsers {
    static class User {
        long id;
        String name;
        String department;
    }

    static void run(Path path) throws IOException {
        RowBind<User> reader = RowBind.read(path, User.class)
                .ignoreWhitespace(true)
                .map("id", "User ID", "Employee ID", "ID")
                .map("name", Duplicate.FIRST, "Full Name", "Name")
                .mapPrefix("department", Duplicate.LAST, "Department", "Dept");

        List<User> preview = reader.read(10);
        long delivered = reader.forEachBatch(5000, batch -> {
            // Insert or otherwise process this batch here.
            System.out.println(batch.size());
            return true;  // false stops before the next record
        });
    }
}
```

Extension selects the parser. CSV defaults to UTF-8. Use `.charset(Charset.forName("GB18030"))` for another encoding. CSV supports a leading BOM, commas, CR/LF/CRLF, quoted line breaks and doubled quotes. Embedded quotes in unquoted fields are rejected.

## Reading and stopping

Every terminal operation reopens the file and starts at the beginning of the selected sheet or CSV. Streams and temporary files close automatically, including on cancellation and exceptions. Keep one reader per thread. Configure between reads, outside callbacks.

| Call | Behavior |
| --- | --- |
| `reader.read(20)` | First 20 data rows in a list. This cap applies to one call. |
| `reader.readAll()` | Collect all data rows within the configured limit. Memory grows with the result. |
| `reader.forEach(row -> process(row))` | Stream one object at a time. Return false to stop. |
| `reader.forEachBatch(5000, batch -> save(batch))` | Stream independent lists, including the last partial batch. Return false to stop after the current batch. |
| `reader.batchSize(5000).forEachBatch(batch -> save(batch))` | Set the persistent batch size. Default 1,000. |
| `reader.limit(12000).forEachBatch(5000, batch -> save(batch))` | Deliver 5,000 + 5,000 + 2,000 if enough rows exist and all callbacks return true. |
| `reader.limit(Long.MAX_VALUE)` | Remove the persistent limit. |
| `reader.headerRow(3)` | Use Excel row 3 or CSV logical record 3 as the header. Default 1. |

Here `process` and `save` are application methods returning boolean. Both callback APIs return the number of rows delivered, including the row or batch that stopped the scan. A stop prevents parsing subsequent records. Input buffers can already contain later bytes. To stop at an individual row, use `forEach`.

### Excel worksheets

```java
RowBind<User> book = RowBind.read(path, User.class);
book.sheet(0).forEachBatch(5000, batch -> save(batch));
book.sheet("Archive").forEach(user -> process(user));
List<User> sample = book.sheet(2).read(10);
```

Indices start at zero in workbook order, including hidden worksheets and skipping chart sheets. The first worksheet is selected by default. Names match exactly. A sheet selection persists until changed. CSV rejects sheet selection.

## Mapping rules

- Writable instance fields, including inherited and private fields, match by Java field name by default. Static, final and synthetic fields are skipped. Reflective access must be permitted. Setters are not called.
- `map("id", "Employee ID", "ID")` replaces the default for `id`. The first alias present wins, even if another alias is farther left. Empty cells never trigger a per-row fallback. Explicit mappings are required. Unmatched implicit fields retain their defaults. A header with no matches is an error.
- Matching is case-insensitive by default. `caseSensitive(true)` enables exact case. `ignoreWhitespace(true)` removes whitespace, including spaces, tabs and line breaks, from both headers and aliases. Data strings are unchanged.
- `mapPrefix("name", "User")` matches headers beginning with User. `prefix(true)` enables prefix matching globally, including implicit field names.
- Multiple columns matching the winning alias fail by default, including normalized or prefix collisions. Use `duplicates(Duplicate.FIRST)` or `duplicates(Duplicate.LAST)` globally, or pass the policy after a field name in `map` or `mapPrefix`. The per-field policy wins. Unused headers and lower-priority aliases do not cause conflicts.
- DTO metadata is cached per class. Each reader caches the last compiled header layout, including column indices, fields and decoders. A different header order or changed matching rule triggers recompilation.
- All-empty data records are skipped. Missing or empty cells preserve field initializers. Spaces count as content. Conversion failures report a one-based row, column and field name.

## Types and limits

Supported field types include String, Object (raw string), byte/short/int/long/float/double/boolean and their wrappers, BigInteger, BigDecimal, enums, LocalDate, LocalTime and LocalDateTime. Use ISO local dates and times, enum constant names, and true/false or 1/0 for booleans. Excel date targets also accept serials with the workbook's 1900 or 1904 epoch, rounded to milliseconds. The fictitious 1900-02-29 is rejected.

XLSX reads stored values, including inline and shared rich text and cached formula results. It does not evaluate formulas, render styles, propagate merged cells, or read legacy XLS, XLSB or encrypted workbooks. Numeric strings reflect stored values, so use text cells for IDs with leading zeros.

For large inputs use callbacks. Heap usage depends on the largest record, current batch, workbook metadata and cached strings. The XLSX reader advances shared strings on demand. Beyond 4,096 entries or 262,144 UTF-16 units it backs strings and offsets with temporary files under `java.io.tmpdir`. A high string index can require reading much of that table even for a short preview. Allow disk space for the UTF-8 payload and 12 bytes per indexed string. These resource estimates assume ordinary, trusted input files.

## Verify

Run `sh verify.sh` with a JDK. The standalone checks require no test framework. For a constrained-heap run use `sh verify.sh 12000000`. It generates temporary input files and verifies each object in 5,000-row batches under `-Xmx32m`. XLSX data is capped at 1,048,575 rows plus a header. The standalone suite is separate from Maven packaging.
