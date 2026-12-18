package io.github.chrislee0.rowbind;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

/**
 * Per-read state shared by all formats. Only the header needs a dense list.
 * Data rows use compact slots, including when several fields share a column.
 */
final class RowScan<T> {
    private final Mapping<T> mapping;
    private final long headerRow;
    private final boolean excel;
    private final long maximum;
    private final Predicate<? super T> action;
    private List<String> header = new ArrayList<>();
    private Mapping.Plan<T> plan;
    private String[] values;
    private boolean nonempty;
    private long count;

    RowScan(Mapping<T> mapping, long headerRow, boolean excel, long maximum, Predicate<? super T> action) {
        this.mapping = mapping;
        this.headerRow = headerRow;
        this.excel = excel;
        this.maximum = maximum;
        this.action = action;
    }

    boolean wants(int column) {
        return plan == null || plan.slot(column) != 0;
    }

    // An unbound column can still be the only nonempty cell in the row.
    void markNonempty() {
        nonempty = true;
    }

    void put(int column, String text) {
        if (plan == null) {
            while (header.size() < column) header.add("");
            header.add(text);
        } else if (!text.isEmpty()) {
            nonempty = true;
            int slot = plan.slot(column);
            if (slot != 0) values[slot] = text;
        }
    }

    boolean end(long number, boolean date1904) {
        if (plan == null) {
            if (number < headerRow) {
                header.clear();
                return true;
            }
            if (number != headerRow) throw missingHeader();
            plan = mapping.compile(header);
            header = null;
            values = new String[plan.width()];
            return true;
        }
        if (!nonempty) return true;
        T object = plan.bind(number, values, excel, date1904);
        Arrays.fill(values, null);
        nonempty = false;
        count++;
        return action.test(object) && count < maximum;
    }

    long delivered() {
        if (plan == null) throw missingHeader();
        return count;
    }

    private IllegalArgumentException missingHeader() {
        return new IllegalArgumentException("Missing header row " + headerRow);
    }
}
