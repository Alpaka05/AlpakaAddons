package net.alpaka.addons.features.soundtrack;

import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.JOrbisAudioStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Looping OGG Vorbis stream backed directly by a local file.
 *
 * Vanilla's {@code LoopingAudioStream} marks a {@code BufferedInputStream} with
 * {@code Integer.MAX_VALUE}, which keeps the entire compressed file in heap memory for as long as
 * it plays. Reopening the file at EOF instead uses constant memory even for large user soundtracks.
 */
final class LoopingFileAudioStream implements AudioStream {
    private static final Logger LOGGER = LoggerFactory.getLogger("alpaka/soundtrack");
    private static final int IO_BUFFER_BYTES = 16 * 1024;

    private final Path path;
    private final boolean looping;
    private final AudioFormat format;
    private InputStream raw;
    private JOrbisAudioStream delegate;
    private boolean closed;

    LoopingFileAudioStream(Path path, boolean looping) throws IOException {
        this.path = path;
        this.looping = looping;
        open();
        this.format = delegate.getFormat();
        if (this.format == null || !SoundtrackLibrary.isSupportedFormat(this.format)) {
            close();
            throw new IOException("Unsupported OpenAL audio format in " + path + ": " + this.format);
        }
    }

    private void open() throws IOException {
        InputStream in = new BufferedInputStream(Files.newInputStream(path), IO_BUFFER_BYTES);
        try {
            this.delegate = new JOrbisAudioStream(in);
            this.raw = in;
        } catch (IOException | RuntimeException e) {
            try {
                in.close();
            } catch (IOException suppressed) {
                e.addSuppressed(suppressed);
            }
            throw e;
        }
    }

    @Override
    public AudioFormat getFormat() {
        return format;
    }

    @Override
    public synchronized ByteBuffer read(int size) throws IOException {
        if (closed || delegate == null) return null;
        ByteBuffer buf = delegate.read(size);
        if (buf != null && buf.hasRemaining()) {
            return buf;
        }
        if (!looping) {
            return null;
        }
        // End of track: reopen cleanly from byte 0 once. If the file vanished, changed format, or
        // yields nothing after reopen, stop cleanly by returning null (which Channel.pumpBuffers
        // treats as EOF without passing a heap buffer to AL10.alBufferData).
        try {
            closeDelegateQuietly();
            if (closed) return null;
            open();
            if (closed) {
                closeDelegateQuietly();
                return null;
            }
            AudioFormat nextFormat = delegate.getFormat();
            if (!formatsMatch(this.format, nextFormat)) {
                LOGGER.warn("Stopping local soundtrack {}: audio format changed on disk", path.getFileName());
                close();
                return null;
            }
            ByteBuffer next = delegate.read(size);
            if (next == null || !next.hasRemaining()) {
                close();
                return null;
            }
            return next;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Could not loop local soundtrack {}: {}", path.getFileName(), e.getMessage());
            try {
                close();
            } catch (IOException ignored) {}
            return null;
        }
    }

    static boolean formatsMatch(AudioFormat a, AudioFormat b) {
        if (a == null || b == null) return false;
        return a.getChannels() == b.getChannels()
                && Float.compare(a.getSampleRate(), b.getSampleRate()) == 0
                && a.getSampleSizeInBits() == b.getSampleSizeInBits();
    }

    @Override
    public synchronized void close() throws IOException {
        closed = true;
        closeDelegateQuietly();
    }

    private void closeDelegateQuietly() throws IOException {
        IOException first = null;
        if (delegate != null) {
            try {
                delegate.close();
            } catch (IOException e) {
                first = e;
            } finally {
                delegate = null;
            }
        }
        if (raw != null) {
            try {
                raw.close();
            } catch (IOException e) {
                if (first == null) first = e;
            } finally {
                raw = null;
            }
        }
        if (first != null) throw first;
    }
}
