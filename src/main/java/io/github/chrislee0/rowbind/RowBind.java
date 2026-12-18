package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Reusable configuration for one input file. Each terminal operation opens its
 * own streams and starts at the beginning. Configure and use on one thread.
 */
public final class RowBind<T> {
    public enum Duplicate { ERROR, FIRST, LAST }

    private final Path file;
    private final boolean excel;
    private final Mapping<T> mapping;
    private Charset charset = StandardCharsets.UTF_8;
    private int sheetIndex;
    private String sheetName;
    private int batchSize = 1000;
    private long limit = Long.MAX_VALUE;
    private long headerRow = 1;
    private boolean reading;
    private boolean allowFormulas;

    private RowBind(Path file, Class<T> type) {
        this.file = Objects.requireNonNull(file, "file");
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        excel = name.endsWith(".xlsx") || name.endsWith(".xlsb");
        if (!excel && !name.endsWith(".csv")) {
            throw new IllegalArgumentException("Expected .xlsx, .xlsb or .csv: " + file);
        }
        mapping = new Mapping<>(type);
    }

    public static <T> RowBind<T> read(Path file, Class<T> type) {
        return new RowBind<>(file, type);
    }

    /** Opt in to valid cached Excel formula results. Never executes formulas. CSV is unaffected. */
    public RowBind<T> allowFormulas(boolean enabled) {
        allowFormulas = enabled;
        return this;
    }

    /** Select by zero-based worksheet index in workbook order. */
    public RowBind<T> sheet(int index) {
        checkExcel();
        if (index < 0) throw new IllegalArgumentException("Negative sheet index");
        sheetIndex = index;
        sheetName = null;
        return this;
    }

    public RowBind<T> sheet(String name) {
        checkExcel();
        sheetName = Objects.requireNonNull(name, "name");
        return this;
    }

    private void checkExcel() {
        if (!excel) throw new IllegalStateException("CSV has no worksheets");
    }

    public RowBind<T> charset(Charset charset) {
        if (excel) throw new IllegalStateException("charset applies only to CSV");
        this.charset = Objects.requireNonNull(charset, "charset");
        return this;
    }

    /** One-based Excel row number or CSV logical record number. */
    public RowBind<T> headerRow(long number) {
        if (number < 1) throw new IllegalArgumentException("headerRow must be positive");
        headerRow = number;
        return this;
    }

    public RowBind<T> caseSensitive(boolean enabled) {
        mapping.caseSensitive(enabled);
        return this;
    }

    public RowBind<T> ignoreWhitespace(boolean enabled) {
        mapping.ignoreWhitespace(enabled);
        return this;
    }

    public RowBind<T> prefix(boolean enabled) {
        mapping.prefix(enabled);
        return this;
    }

    public RowBind<T> duplicates(Duplicate policy) {
        mapping.duplicates(policy);
        return this;
    }

    /** Called with unmodified text and the actual header unless a field converter is set. */
    public RowBind<T> globalConverter(BiFunction<String, String, String> converter) {
        mapping.globalConverter(Objects.requireNonNull(converter, "converter"));
        return this;
    }

    /** Strict local date/time pattern, supporting year-of-era patterns such as yyyy-MM-dd. */
    public static DateTimeFormatter dateFormat(String pattern) {
        return new DateTimeFormatterBuilder().appendPattern(pattern)
                .parseDefaulting(ChronoField.ERA, 1)
                .toFormatter().withResolverStyle(ResolverStyle.STRICT);
    }

    /** Match ordered, required headers. */
    public RowBind<T> map(String field, String... headers) {
        mapping.add(field, null, false, headers, null, null);
        return this;
    }

    public RowBind<T> map(String field, Duplicate policy, String... headers) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), false, headers, null, null);
        return this;
    }

    /** Convert raw text before type conversion. Omit headers to match the field name. */
    public RowBind<T> map(String field, Function<String, String> converter, String... headers) {
        mapping.add(field, null, false, headers,
                null, Objects.requireNonNull(converter, "converter"));
        return this;
    }

    public RowBind<T> map(String field, Duplicate policy, Function<String, String> converter, String... headers) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), false, headers,
                null, Objects.requireNonNull(converter, "converter"));
        return this;
    }

    /** Parse date/time text after any global conversion. */
    public RowBind<T> map(String field, DateTimeFormatter format, String... headers) {
        mapping.add(field, null, false, headers,
                Objects.requireNonNull(format, "format"), null);
        return this;
    }

    public RowBind<T> map(String field, Duplicate policy, DateTimeFormatter format, String... headers) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), false, headers,
                Objects.requireNonNull(format, "format"), null);
        return this;
    }

    /** Apply only the field converter, then parse the resulting date/time text. */
    public RowBind<T> map(String field, DateTimeFormatter format, Function<String, String> converter,
                          String... headers) {
        mapping.add(field, null, false, headers,
                Objects.requireNonNull(format, "format"), Objects.requireNonNull(converter, "converter"));
        return this;
    }

    public RowBind<T> map(String field, Duplicate policy, DateTimeFormatter format,
                          Function<String, String> converter, String... headers) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), false, headers,
                Objects.requireNonNull(format, "format"), Objects.requireNonNull(converter, "converter"));
        return this;
    }

    /** Match ordered, required prefixes. */
    public RowBind<T> mapPrefix(String field, String... prefixes) {
        mapping.add(field, null, true, prefixes, null, null);
        return this;
    }

    public RowBind<T> mapPrefix(String field, Duplicate policy, String... prefixes) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), true, prefixes, null, null);
        return this;
    }

    /** Convert raw text before type conversion. Omit prefixes to match the field name. */
    public RowBind<T> mapPrefix(String field, Function<String, String> converter, String... prefixes) {
        mapping.add(field, null, true, prefixes,
                null, Objects.requireNonNull(converter, "converter"));
        return this;
    }

    public RowBind<T> mapPrefix(String field, Duplicate policy, Function<String, String> converter,
                                String... prefixes) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), true, prefixes,
                null, Objects.requireNonNull(converter, "converter"));
        return this;
    }

    /** Parse date/time text after any global conversion. */
    public RowBind<T> mapPrefix(String field, DateTimeFormatter format, String... prefixes) {
        mapping.add(field, null, true, prefixes,
                Objects.requireNonNull(format, "format"), null);
        return this;
    }

    public RowBind<T> mapPrefix(String field, Duplicate policy, DateTimeFormatter format, String... prefixes) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), true, prefixes,
                Objects.requireNonNull(format, "format"), null);
        return this;
    }

    /** Apply only the field converter, then parse the resulting date/time text. */
    public RowBind<T> mapPrefix(String field, DateTimeFormatter format, Function<String, String> converter,
                                String... prefixes) {
        mapping.add(field, null, true, prefixes,
                Objects.requireNonNull(format, "format"), Objects.requireNonNull(converter, "converter"));
        return this;
    }

    public RowBind<T> mapPrefix(String field, Duplicate policy, DateTimeFormatter format,
                                Function<String, String> converter, String... prefixes) {
        mapping.add(field, Objects.requireNonNull(policy, "policy"), true, prefixes,
                Objects.requireNonNull(format, "format"), Objects.requireNonNull(converter, "converter"));
        return this;
    }

    public RowBind<T> batchSize(int size) {
        if (size < 1) throw new IllegalArgumentException("batchSize must be positive");
        batchSize = size;
        return this;
    }

    /** Cap subsequent operations, excluding the header and blank records. */
    public RowBind<T> limit(long rows) {
        if (rows < 0) throw new IllegalArgumentException("Negative row limit");
        limit = rows;
        return this;
    }

    /** Materialize all rows within the configured limit. Use callbacks for large files. */
    public List<T> readAll() throws IOException {
        return read(limit);
    }

    /** Materialize at most the first n rows without changing the configured limit. */
    public List<T> read(long n) throws IOException {
        if (n < 0) throw new IllegalArgumentException("Negative row count");
        List<T> result = new ArrayList<>();
        scan(Math.min(limit, n), result::add);
        return result;
    }

    /** Return false from the callback to stop. Returns the number of delivered rows. */
    public long forEach(Predicate<? super T> action) throws IOException {
        return scan(limit, Objects.requireNonNull(action));
    }

    public long forEachBatch(Predicate<? super List<T>> action) throws IOException {
        return forEachBatch(batchSize, action);
    }

    /** Delivers distinct lists, including a final partial batch on success or limit. */
    public long forEachBatch(int size, Predicate<? super List<T>> action) throws IOException {
        if (size < 1) throw new IllegalArgumentException("Batch size must be positive");
        Objects.requireNonNull(action);
        class Batches implements Predicate<T> {
            List<T> rows = new ArrayList<>(Math.min(size, 8192));
            public boolean test(T row) {
                rows.add(row);
                if (rows.size() < size) return true;
                List<T> full = rows;
                rows = new ArrayList<>(Math.min(size, 8192));
                return action.test(full);
            }
        }
        Batches batches = new Batches();
        long count = scan(limit, batches);
        if (!batches.rows.isEmpty()) action.test(batches.rows);
        return count;
    }

    private long scan(long maximum, Predicate<? super T> action) throws IOException {
        if (reading) throw new IllegalStateException("Recursive read on the same reader");
        if (maximum == 0) return 0;
        class Scan implements Rows {
            final long header = headerRow;
            Mapping.Plan<T> plan;
            long count;

            public boolean accept(long number, List<String> cells, boolean date1904) {
                if (number < header) return true;
                if (plan == null) {
                    if (number != header) throw new IllegalArgumentException("Missing header row " + header);
                    plan = mapping.compile(cells);
                    return true;
                }
                if (blank(cells)) return true;
                T obj = plan.bind(number, cells, excel, date1904);
                count++;
                return action.test(obj) && count < maximum;
            }
        }
        Scan scan = new Scan();
        reading = true;
        try {
            if (excel) Excel.read(file, sheetIndex, sheetName, allowFormulas, scan);
            else Csv.read(file, charset, scan);
            if (scan.plan == null) throw new IllegalArgumentException("Missing header row " + scan.header);
            return scan.count;
        } finally {
            reading = false;
        }
    }

    private static boolean blank(List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            if (!cells.get(i).isEmpty()) return false;
        }
        return true;
    }

    interface Rows {
        boolean accept(long number, List<String> cells, boolean date1904);
    }
}
