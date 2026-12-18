package io.github.chrislee0.rowbind;

import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Fixed-size disk index plus variable-length UTF-8 payload. */
final class StringStore implements Closeable {
    private static final int RECORD_BYTES = 12;
    private final Spool data = new Spool();
    private final Spool index;
    private final ByteBuffer record = ByteBuffer.allocate(RECORD_BYTES);

    StringStore() throws IOException {
        try {
            index = new Spool();
        } catch (IOException | RuntimeException e) {
            data.close();
            throw e;
        }
    }

    void add(String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        record.clear();
        record.putLong(data.size).putInt(bytes.length);
        index.append(record.array());
        data.append(bytes);
    }

    String get(int id) throws IOException {
        record.clear();
        index.read((long) id * RECORD_BYTES, record);
        record.flip();
        long offset = record.getLong();
        ByteBuffer bytes = ByteBuffer.allocate(record.getInt());
        data.read(offset, bytes);
        return new String(bytes.array(), StandardCharsets.UTF_8);
    }

    @Override public void close() throws IOException {
        try {
            index.close();
        } finally {
            data.close();
        }
    }

    private static final class Spool implements Closeable {
        private final ByteBuffer buffer = ByteBuffer.allocate(65536);
        private final FileChannel channel;
        private long size;

        Spool() throws IOException {
            Path file = Files.createTempFile("rowbind-", ".tmp");
            try {
                channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE,
                        StandardOpenOption.DELETE_ON_CLOSE);
            } catch (IOException | RuntimeException e) {
                Files.deleteIfExists(file);
                throw e;
            }
        }

        void append(byte[] bytes) throws IOException {
            int pos = 0;
            while (pos < bytes.length) {
                if (!buffer.hasRemaining()) flush();
                int n = Math.min(buffer.remaining(), bytes.length - pos);
                buffer.put(bytes, pos, n);
                pos += n;
            }
            size += bytes.length;
        }

        void read(long offset, ByteBuffer target) throws IOException {
            if (offset + target.remaining() > size - buffer.position()) flush();
            while (target.hasRemaining()) {
                int n = channel.read(target, offset);
                if (n < 0) throw new EOFException("Truncated shared string store");
                offset += n;
            }
        }

        private void flush() throws IOException {
            buffer.flip();
            while (buffer.hasRemaining()) channel.write(buffer);
            buffer.clear();
        }

        @Override public void close() throws IOException {
            // The files are disposable, so pending writes can be discarded.
            channel.close();
        }
    }
}
