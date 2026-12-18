package io.github.chrislee0.rowbind;

import java.io.Closeable;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;

/**
 * Advance the SST only up to the highest referenced index. Keep a small hot
 * set. Once it fills, spill the complete prefix and append new entries on disk.
 */
final class SharedStrings implements Closeable {
    private static final int MAX_ENTRIES = 4096;
    private static final int MAX_CHARS = 256 * 1024;

    private final ZipFile zip;
    private final String path;
    private final XMLInputFactory factory;
    private final Map<Integer, String> hot = new LinkedHashMap<>(128, 0.75f, true);
    private int chars;
    private int count;
    private Xml xml;
    private final boolean binary;
    private Biff biff;
    private StringStore store;

    SharedStrings(ZipFile zip, String path, XMLInputFactory factory, boolean binary) {
        this.zip = zip;
        this.path = path;
        this.factory = factory;
        this.binary = binary;
    }

    String get(int index) throws IOException, XMLStreamException {
        if (index < 0 || path == null) throw new IOException("Invalid shared string index " + index);
        String value = hot.get(index);
        if (value != null) return value;
        if (index < count) {
            value = store.get(index);
            cache(index, value);
            return value;
        }
        while ((value = nextString()) != null) {
            if (store == null && (count >= MAX_ENTRIES || chars + value.length() > MAX_CHARS)) {
                store = new StringStore();
                // Access order differs from SST order. Preserve numeric IDs on disk.
                for (int i = 0; i < count; i++) store.add(hot.get(i));
            }
            if (store != null) store.add(value);
            int id = count++;
            if (store == null || id == index) cache(id, value);
            if (id == index) return value;
        }
        throw new IOException("Missing shared string " + index);
    }

    private String nextString() throws IOException, XMLStreamException {
        if (binary) {
            if (biff == null) biff = new Biff(zip, path);
            int type;
            while ((type = biff.next()) >= 0) {
                if (type == 19) return biff.rich(); // BrtSSTItem
            }
        } else {
            if (xml == null) xml = new Xml(zip, path, factory);
            while (xml.next()) {
                if (xml.start("si")) return xml.richText("si");
            }
        }
        return null;
    }

    private void cache(int index, String value) {
        hot.put(index, value);
        chars += value.length();
        while (hot.size() > MAX_ENTRIES || chars > MAX_CHARS) {
            Integer oldest = hot.keySet().iterator().next();
            chars -= hot.remove(oldest).length();
        }
    }

    @Override public void close() throws IOException {
        try {
            if (xml != null) xml.close();
            if (biff != null) biff.close();
        } finally {
            if (store != null) store.close();
        }
    }
}
