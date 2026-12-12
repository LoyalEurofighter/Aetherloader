package aether.core.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicLong;

public final class BytecodeDiskCache {

    private final Path cacheDir;
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    public BytecodeDiskCache(Path cacheDir) {
        this.cacheDir = cacheDir;
    }

    public byte[] get(String className, byte[] rawBytes, String fingerprint) {
        if (cacheDir == null) {
            return null;
        }
        Path entryPath = entryPath(className, rawBytes, fingerprint);
        if (Files.isRegularFile(entryPath)) {
            try {
                byte[] cached = Files.readAllBytes(entryPath);
                hits.incrementAndGet();
                return cached;
            } catch (IOException ignored) {
                return null;
            }
        }
        misses.incrementAndGet();
        return null;
    }

    public void put(String className, byte[] rawBytes, String fingerprint, byte[] transformedBytes) {
        if (cacheDir == null) {
            return;
        }
        try {
            Files.createDirectories(cacheDir);
            Files.write(entryPath(className, rawBytes, fingerprint), transformedBytes);
        } catch (IOException ignored) {
        }
    }

    public long hits() {
        return hits.get();
    }

    public long misses() {
        return misses.get();
    }

    private Path entryPath(String className, byte[] rawBytes, String fingerprint) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(className.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(fingerprint.getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(rawBytes);
            String hash = HexFormat.of().formatHex(md.digest());
            return cacheDir.resolve(hash + ".class");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
