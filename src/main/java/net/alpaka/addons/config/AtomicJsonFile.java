package net.alpaka.addons.config;

import net.alpaka.addons.AlpakaAddons;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Reading and writing the mod's JSON files without ever leaving a half-written one behind.
 *
 * A file is written next to its target and moved into place, so a crash, a full disk or a killed
 * game in the middle of a write leaves the previous file intact instead of an empty one. The config
 * used to be written straight into place with a truncating writer, and an empty alpaka.json then
 * crashed every launch.
 *
 * The caller serialises to a string first, so a serialisation error can never reach the disk either.
 */
public final class AtomicJsonFile {
    private AtomicJsonFile() {}

    /**
     * The file's text, or null when it does not exist. Throws IOException when it can't be read at
     * all, which every store takes as "maybe intact, leave it alone", and {@link Undecodable} when
     * its bytes are no UTF-8, which is damage like any JSON error. Stores that tell the two apart read
     * with {@link #readBytes} and decode inside their parse step with {@link #text}.
     */
    public static String read(File file) throws IOException {
        byte[] bytes = readBytes(file);
        return bytes == null ? null : text(bytes);
    }

    /** The file's bytes, or null when it does not exist; also clears what a killed write left. */
    public static byte[] readBytes(File file) throws IOException {
        removeStrayTemps(file);
        if (!file.exists()) return null;
        return Files.readAllBytes(file.toPath());
    }

    /**
     * The bytes as UTF-8. Bytes that are no UTF-8 (a write cut off inside a character, an editor
     * that saved Latin-1) throw rather than turn into U+FFFD: replaced quietly, the next save would
     * write the loss into the file and, a start later, into its backup.
     */
    public static String text(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new Undecodable(e);
        }
    }

    /** The file's bytes are no UTF-8: damaged, like JSON that doesn't parse. */
    public static final class Undecodable extends com.google.gson.JsonParseException {
        Undecodable(CharacterCodingException cause) {
            super("the file is not UTF-8", cause);
        }
    }

    /**
     * Deletes temporary files {@link #write} left beside the file when the game was killed in the
     * middle of a write ({@code finally} never ran). Only ones older than a minute, so a write going
     * on in another thread keeps its own.
     */
    private static void removeStrayTemps(File file) {
        File dir = file.getAbsoluteFile().getParentFile();
        if (dir == null || !dir.isDirectory()) return;
        long cutoff = System.currentTimeMillis() - 60_000L;
        String prefix = file.getName() + ".";
        try (DirectoryStream<Path> temps = Files.newDirectoryStream(dir.toPath(), glob(prefix) + "*.tmp")) {
            for (Path temp : temps) {
                String middle = temp.getFileName().toString();
                middle = middle.substring(prefix.length(), middle.length() - ".tmp".length());
                if (!middle.matches("-?[0-9a-f]{1,16}")) continue;
                if (Files.getLastModifiedTime(temp).toMillis() < cutoff) Files.deleteIfExists(temp);
            }
        } catch (IOException | RuntimeException e) {
            AlpakaAddons.LOGGER.debug("Could not clean up temporary files beside {}", file, e);
        }
    }

    /** The name with the characters a glob treats specially escaped. */
    private static String glob(String name) {
        return name.replaceAll("([\\\\*?\\[\\]{}])", "\\\\$1");
    }

    /**
     * Writes {@code json} to {@code file}: to a temporary file beside it first, then moved over it.
     *
     * An atomic move where the filesystem offers one, a plain replace where it does not. A drive a
     * cloud client provides may refuse both, and then the text is written in place; that gives up the
     * atomicity rather than the save, and callers that care keep a backup for that window.
     *
     * Each write has a temporary file of its own, so two threads saving the same file at once never
     * write into each other's, and the temporary file is gone afterwards however the write ends.
     */
    public static void write(File file, String json) throws IOException {
        File dir = file.getAbsoluteFile().getParentFile();
        if (dir != null && !dir.isDirectory()) Files.createDirectories(dir.toPath());

        Path target = file.toPath();
        Path temp = new File(dir, file.getName() + "." + Long.toHexString(ThreadLocalRandom.current().nextLong()) + ".tmp").toPath();
        try {
            Files.writeString(temp, json, StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            try {
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException notAtomic) {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException moveFailed) {
                AlpakaAddons.LOGGER.warn("Could not move {} into place; writing it in place", file.getAbsolutePath());
                Files.writeString(target, json, StandardCharsets.UTF_8);
            }
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException e) {
                AlpakaAddons.LOGGER.warn("Could not delete the temporary file {}", temp, e);
            }
        }
    }

    /**
     * Moves a file that could not be read out of the way, as {@code <name>.corrupt-<time>}, so the
     * next write does not replace it and whatever it held can still be recovered by hand.
     */
    public static File quarantine(File file) {
        File aside = new File(file.getAbsoluteFile().getParentFile(), file.getName() + ".corrupt-" + System.currentTimeMillis());
        try {
            Files.move(file.toPath(), aside.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return aside;
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not move the unreadable {} aside", file.getAbsolutePath(), e);
            return null;
        }
    }

    /** Copies {@code file} to {@code backup}, replacing it. Failures are logged, not thrown. */
    public static void backup(File file, File backup) {
        try {
            Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            AlpakaAddons.LOGGER.warn("Could not back up {}", file.getAbsolutePath(), e);
        }
    }
}
