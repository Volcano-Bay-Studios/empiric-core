package xyz.volcanobay.empiric.core.content;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;

/**
 * Downloaded content files on the client, stored by hash under {@code <root>/<first two>/<hash>}. The same file from
 * two servers, or from two versions of one, is stored once. A file only lands in the cache once its hash checks out.
 */
public final class ContentCache {

    private final Path root;

    public ContentCache(Path root) {
        this.root = root;
    }

    public Path root() {
        return root;
    }

    public boolean has(String hash) {
        return ContentHash.isValid(hash) && Files.isRegularFile(path(hash));
    }

    public Path path(String hash) {
        if (!ContentHash.isValid(hash)) {
            throw new IllegalArgumentException("Not a content hash: " + hash);
        }
        return root.resolve(hash.substring(0, 2)).resolve(hash);
    }

    public byte[] read(String hash) throws IOException {
        return Files.readAllBytes(path(hash));
    }

    /**
     * Starts writing a file that arrives in pieces.
     */
    public Download begin(String hash, long size) throws IOException {
        Path target = path(hash);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), hash, ".part");
        return new Download(hash, size, target, temp);
    }

    public final class Download implements AutoCloseable {

        private final String hash;
        private final long size;
        private final Path target;
        private final Path temp;
        private final OutputStream out;
        private final MessageDigest digest = ContentHash.digest();
        private long written;
        private boolean done;

        private Download(String hash, long size, Path target, Path temp) throws IOException {
            this.hash = hash;
            this.size = size;
            this.target = target;
            this.temp = temp;
            this.out = Files.newOutputStream(temp);
        }

        public String hash() {
            return hash;
        }

        public long written() {
            return written;
        }

        public long size() {
            return size;
        }

        public void append(byte[] bytes) throws IOException {
            if (written + bytes.length > size) {
                throw new IOException("Got more than the " + size + " bytes announced for " + hash);
            }
            out.write(bytes);
            digest.update(bytes);
            written += bytes.length;
        }

        public boolean complete() {
            return written == size;
        }

        /**
         * Checks the hash and moves the file into the cache.
         *
         * @throws IOException if it is short or its hash doesn't match, and then nothing is kept
         */
        public void finish() throws IOException {
            out.close();
            done = true;
            String actual = ContentHash.hex(digest);
            if (written != size || !actual.equals(hash)) {
                Files.deleteIfExists(temp);
                throw new IOException("Downloaded file " + hash + " is damaged (got " + written + " of " + size + " bytes, hash " + actual + ")");
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }

        @Override
        public void close() throws IOException {
            if (!done) {
                out.close();
                Files.deleteIfExists(temp);
                done = true;
            }
        }
    }
}
