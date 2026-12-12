package aether.core.cache;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

public final class JarRemapCache {

    public static final String DEFAULT_LOADER_VERSION = "aether-1.0.0";

    private final Path cacheDir;
    private final String loaderVersion;
    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();

    public JarRemapCache(Path cacheDir) {
        this(cacheDir, DEFAULT_LOADER_VERSION);
    }

    public JarRemapCache(Path cacheDir, String loaderVersion) {
        this.cacheDir = cacheDir;
        this.loaderVersion = loaderVersion == null ? DEFAULT_LOADER_VERSION : loaderVersion;
    }

    public Path getOrRemapJar(Path sourceJar, String mappingFingerprint, Function<byte[], byte[]> classRemapper)
            throws IOException {
        if (sourceJar == null || !Files.isRegularFile(sourceJar)) {
            throw new IOException("Source JAR does not exist: " + sourceJar);
        }
        String fingerprint = mappingFingerprint == null ? "" : mappingFingerprint;
        String sha = computeSha256(sourceJar, fingerprint);
        String prefix = sha.substring(0, 16);
        String stem = stripExtension(sourceJar.getFileName().toString());
        Path cachedJar = cacheDir.resolve(stem + "-" + prefix + ".jar");

        if (Files.isRegularFile(cachedJar)) {
            hits.incrementAndGet();
            return cachedJar;
        }

        misses.incrementAndGet();
        Files.createDirectories(cacheDir);
        Path tmpJar = cacheDir.resolve(stem + "-" + prefix + ".jar.tmp");
        try (JarFile input = new JarFile(sourceJar.toFile());
             JarOutputStream out = new JarOutputStream(Files.newOutputStream(tmpJar))) {
            Enumeration<JarEntry> entries = input.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                JarEntry copy = new JarEntry(entry.getName());
                out.putNextEntry(copy);
                if (!entry.isDirectory()) {
                    try (InputStream in = input.getInputStream(entry)) {
                        byte[] raw = in.readAllBytes();
                        byte[] finalBytes = entry.getName().endsWith(".class")
                                ? classRemapper.apply(raw)
                                : raw;
                        out.write(finalBytes);
                    }
                }
                out.closeEntry();
            }
        }
        Files.move(tmpJar, cachedJar, StandardCopyOption.REPLACE_EXISTING);
        return cachedJar;
    }

    public String computeSha256(Path sourceJar, String mappingFingerprint) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            try (InputStream in = Files.newInputStream(sourceJar)) {
                int read;
                while ((read = in.read(buf)) >= 0) {
                    md.update(buf, 0, read);
                }
            }
            md.update((byte) 0);
            md.update((mappingFingerprint == null ? "" : mappingFingerprint).getBytes(StandardCharsets.UTF_8));
            md.update((byte) 0);
            md.update(loaderVersion.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public long hits() {
        return hits.get();
    }

    public long misses() {
        return misses.get();
    }

    private static String stripExtension(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }
}
