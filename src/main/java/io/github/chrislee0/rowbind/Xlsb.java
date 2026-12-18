package io.github.chrislee0.rowbind;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLStreamException;

/** Workbook and worksheet streams, using MS-XLSB section 2.3.2 record numbers. */
final class Xlsb extends Excel {
    private static final int ROW = 0, BLANK = 1, RK = 2, ERROR = 3, BOOL = 4, REAL = 5,
            STRING = 6, SHARED = 7, FORMULA_STRING = 8, FORMULA_NUMBER = 9,
            FORMULA_BOOL = 10, FORMULA_ERROR = 11, RICH = 62;
    private static final int BEGIN_DATA = 145, END_DATA = 146, WB_PROP = 153, BUNDLE_SHEET = 156;

    Xlsb(ZipFile zip) {
        super(zip);
    }

    @Override void select(String workbook) throws IOException {
        try (Biff in = new Biff(zip, workbook)) {
            int type;
            while ((type = in.next()) >= 0) {
                if (type == WB_PROP) date1904 = (in.i32() & 1) != 0;
                if (type != BUNDLE_SHEET) continue;
                in.skip(4); // visibility
                // Some older producers insert a reserved DWORD before the nonzero sheet ID.
                if (in.i32() == 0) in.skip(4);
                int length = in.i32();
                if (length != -1 && selectSheet(in.wide(length), in.wide())) return;
            }
        }
    }

    @Override void rows(String path, SharedStrings table, RowBind.Rows sink) throws IOException, XMLStreamException {
        try (Biff in = new Biff(zip, path)) {
            List<String> cells = new ArrayList<>();
            long row = 0;
            boolean inData = false;
            int type;
            while ((type = in.next()) >= 0) {
                if (type == BEGIN_DATA) inData = true;
                if (!inData) continue;
                if (type == ROW || type == END_DATA) {
                    if (row != 0 && !sink.accept(row, cells, date1904)) return;
                    if (type == END_DATA) return;
                    long next = 1L + in.i32();
                    if (next <= row || next > 1048576) throw new IOException("Invalid XLSB row " + next);
                    row = next;
                    cells.clear();
                } else if (type <= 18 || type == RICH) {
                    if (row == 0) throw new IOException("XLSB cell before first row");
                    // Short cell variants omit the column and follow the previous cell.
                    boolean shortCell = type >= 12 && type <= 18;
                    int col = shortCell ? cells.size() : in.i32();
                    if (col < cells.size() || col >= 16384) throw new IOException("Invalid XLSB column " + col);
                    while (cells.size() < col) cells.add("");
                    in.skip(4); // style and phonetic flags
                    cells.add(value(in, shortCell ? type - 11 : type, row, col, table));
                }
            }
            throw new IOException("Missing XLSB end of worksheet data");
        }
    }

    private String value(Biff in, int type, long row, int col, SharedStrings table)
            throws IOException, XMLStreamException {
        boolean formula = type >= FORMULA_STRING && type <= FORMULA_ERROR;
        if (formula) checkFormula(row, col);
        try {
            String result;
            switch (type) {
                case BLANK: return "";
                case RK: return rk(in.i32());
                case ERROR: return error(in.u8());
                case RICH: return in.rich();
                case SHARED: return table.get(in.i32());
                case STRING:
                case FORMULA_STRING:
                    result = in.wide();
                    break;
                case REAL:
                case FORMULA_NUMBER:
                    result = number(in.real());
                    break;
                case BOOL:
                case FORMULA_BOOL:
                    int flag = in.u8();
                    if (flag > 1) throw new IOException("Invalid boolean result");
                    result = flag == 0 ? "0" : "1";
                    break;
                case FORMULA_ERROR:
                    throw new IOException("Excel error " + error(in.u8()));
                default: throw new IOException("Unknown XLSB cell type " + type);
            }
            if (formula) in.formulaTail();
            return result;
        } catch (IOException e) {
            if (!formula) throw e;
            IOException failure = formulaError(row, col, e.getMessage());
            failure.initCause(e);
            throw failure;
        }
    }

    private static String rk(int raw) throws IOException {
        // Two low bits select /100 scaling and signed integer vs high IEEE-754 bits.
        double value = (raw & 2) != 0 ? raw >> 2 : Double.longBitsToDouble((long) (raw & ~3) << 32);
        return number((raw & 1) == 0 ? value : value / 100.0);
    }

    private static String number(double value) throws IOException {
        if (!Double.isFinite(value)) throw new IOException("Non-finite numeric result");
        if (Math.abs(value) <= 9007199254740991L && value == (long) value) return Long.toString((long) value);
        return Double.toString(value);
    }

    private static String error(int code) {
        switch (code) {
            case 0: return "#NULL!";
            case 7: return "#DIV/0!";
            case 15: return "#VALUE!";
            case 23: return "#REF!";
            case 29: return "#NAME?";
            case 36: return "#NUM!";
            case 42: return "#N/A";
            case 43: return "#GETTING_DATA";
            default: return "#ERROR(" + code + ")";
        }
    }
}
