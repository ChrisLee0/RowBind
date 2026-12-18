package io.github.chrislee0.rowbind;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/** One streaming cursor per open package part. */
final class Xml implements Closeable {
    private final InputStream input;
    final XMLStreamReader reader;

    static XMLInputFactory factory() {
        XMLInputFactory factory = XMLInputFactory.newFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        factory.setXMLResolver((publicId, systemId, base, ns) -> {
            throw new XMLStreamException("External XML references are disabled");
        });
        return factory;
    }

    Xml(ZipFile zip, String path, XMLInputFactory factory) throws IOException, XMLStreamException {
        ZipEntry entry = zip.getEntry(path);
        if (entry == null) throw new IOException("Missing XLSX part: " + path);
        input = zip.getInputStream(entry);
        try {
            reader = factory.createXMLStreamReader(input);
        } catch (XMLStreamException | RuntimeException e) {
            input.close();
            throw e;
        }
    }

    boolean next() throws XMLStreamException {
        while (reader.hasNext()) {
            int event = reader.next();
            if (event == XMLStreamConstants.START_ELEMENT || event == XMLStreamConstants.END_ELEMENT) return true;
            if (event == XMLStreamConstants.DTD) throw new XMLStreamException("DTD is disabled");
        }
        return false;
    }

    boolean start(String tag) {
        return reader.isStartElement() && tag.equals(reader.getLocalName());
    }

    boolean end(String tag) {
        return reader.isEndElement() && tag.equals(reader.getLocalName());
    }

    String attr(String name) {
        return reader.getAttributeValue(null, name);
    }

    String required(String name) throws IOException {
        for (int i = 0; i < reader.getAttributeCount(); i++) {
            if (reader.getAttributeLocalName(i).equals(name)) return reader.getAttributeValue(i);
        }
        throw new IOException("Missing " + name + " on " + reader.getLocalName());
    }

    /** Join rich text runs, excluding phonetic annotations. */
    String richText(String parent) throws XMLStreamException {
        String first = null;
        StringBuilder joined = null;
        boolean phonetic = false;
        while (next() && !end(parent)) {
            if (start("rPh")) phonetic = true;
            if (end("rPh")) phonetic = false;
            if (start("t") && !phonetic) {
                String run = unescape(reader.getElementText());
                if (first == null) first = run;
                else {
                    if (joined == null) joined = new StringBuilder(first);
                    joined.append(run);
                }
            }
        }
        return joined == null ? (first == null ? "" : first) : joined.toString();
    }

    // One pass only: _x005F_x0041_ encodes the literal text _x0041_.
    static String unescape(String value) {
        int pos = value.indexOf("_x");
        if (pos < 0) return value;
        StringBuilder out = new StringBuilder(value.length());
        int from = 0;
        while (pos >= 0 && pos + 6 < value.length()) {
            int code = 0;
            if (value.charAt(pos + 6) == '_') {
                for (int i = pos + 2; i < pos + 6; i++) {
                    int digit = Character.digit(value.charAt(i), 16);
                    if (digit < 0) { code = -1; break; }
                    code = code * 16 + digit;
                }
                if (code >= 0) {
                    out.append(value, from, pos).append((char) code);
                    from = pos + 7;
                }
            }
            pos = value.indexOf("_x", Math.max(pos + 2, from));
        }
        return out.append(value, from, value.length()).toString();
    }

    @Override public void close() throws IOException {
        try {
            reader.close();
        } catch (XMLStreamException e) {
            throw new IOException(e);
        } finally {
            input.close();
        }
    }
}
