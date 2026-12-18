package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class Csv {
    private enum State { START, TEXT, QUOTED, AFTER_QUOTE }

    private final RowBind.Rows sink;
    private final List<String> cells = new ArrayList<>();
    private final StringBuilder field = new StringBuilder();
    private State state = State.START;
    private long record = 1;
    private boolean afterCR;

    private Csv(RowBind.Rows sink) {
        this.sink = sink;
    }

    static void read(Path file, Charset charset, RowBind.Rows sink) throws IOException {
        try (Reader in = new InputStreamReader(Files.newInputStream(file), charset.newDecoder())) {
            new Csv(sink).parse(in);
        }
    }

    // Parse logical records across buffer boundaries, including newlines in quotes.
    private void parse(Reader in) throws IOException {
        char[] buffer = new char[32768];
        boolean first = true;
        int n;
        while ((n = in.read(buffer)) != -1) {
            for (int i = 0; i < n; i++) {
                char c = buffer[i];
                if (first) {
                    first = false;
                    if (c == '\ufeff') continue;
                }
                if (afterCR) {
                    afterCR = false;
                    if (c == '\n') continue;
                }
                if (state == State.QUOTED) {
                    if (c == '"') state = State.AFTER_QUOTE;
                    else field.append(c);
                } else if (c == ',') {
                    endField();
                } else if (c == '\r' || c == '\n') {
                    if (!endRow()) return;
                    afterCR = c == '\r';
                } else if (c == '"') {
                    if (state == State.TEXT) throw error("Quote in unquoted field");
                    if (state == State.AFTER_QUOTE) field.append('"');
                    state = State.QUOTED;
                } else {
                    if (state == State.AFTER_QUOTE) throw error("Text after closing quote");
                    field.append(c);
                    state = State.TEXT;
                }
            }
        }
        if (state == State.QUOTED) throw error("Unclosed quote");
        if (state != State.START || !cells.isEmpty()) endRow();
    }

    private void endField() {
        cells.add(field.toString());
        field.setLength(0);
        state = State.START;
    }

    private boolean endRow() {
        endField();
        boolean more = sink.accept(record++, cells, false);
        cells.clear();
        return more;
    }

    private IOException error(String message) {
        return new IOException("CSV record " + record + ", field " + (cells.size() + 1) + ": " + message);
    }
}
