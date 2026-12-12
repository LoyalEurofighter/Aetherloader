package aether.core.launch;

import aether.core.json.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class VersionManifestParser {

    public record LibraryEntry(
            String name,
            Path artifactPath,
            Path nativeJarPath
    ) {}

    public record VersionManifest(
            String id,
            String mainClass,
            String assetIndexId,
            List<LibraryEntry> libraries,
            List<Path> resolvedJars,
            List<Path> nativeJars
    ) {}

    public static VersionManifest parse(Path manifestFile, Path librariesDir) throws IOException {
        return parse(Files.readString(manifestFile), librariesDir, currentOsName());
    }

    public static VersionManifest parse(String jsonContent, Path librariesDir, String targetOs) {
        Map<String, Object> root = JsonParser.parseObject(jsonContent);
        String id = asString(root.get("id"), "unknown");
        String mainClass = asString(root.get("mainClass"), "net.minecraft.client.main.Main");

        String assetIndexId = id;
        Object assetIndexObj = root.get("assetIndex");
        if (assetIndexObj instanceof Map<?, ?> assetMap) {
            assetIndexId = asString(assetMap.get("id"), id);
        }

        List<LibraryEntry> entries = new ArrayList<>();
        List<Path> resolvedJars = new ArrayList<>();
        List<Path> nativeJars = new ArrayList<>();

        Object libsObj = root.get("libraries");
        if (libsObj instanceof List<?> libsList) {
            for (Object item : libsList) {
                if (!(item instanceof Map<?, ?> libMap)) {
                    continue;
                }
                if (!matchesOsRules(libMap.get("rules"), targetOs)) {
                    continue;
                }
                String name = asString(libMap.get("name"), "");
                Path baseDir = librariesDir != null ? librariesDir : Path.of("libraries");
                Path artifactPath = null;
                Path nativePath = null;

                Object downloadsObj = libMap.get("downloads");
                if (downloadsObj instanceof Map<?, ?> downloads) {
                    if (downloads.get("artifact") instanceof Map<?, ?> artifact) {
                        String rel = asString(artifact.get("path"), null);
                        if (rel != null) {
                            artifactPath = baseDir.resolve(rel);
                        }
                    }
                    if (downloads.get("classifiers") instanceof Map<?, ?> classifiers && libMap.get("natives") instanceof Map<?, ?> nativesMap) {
                        String nativeKey = asString(nativesMap.get(targetOs), null);
                        if (nativeKey != null && classifiers.get(nativeKey) instanceof Map<?, ?> nativeArtifact) {
                            String rel = asString(nativeArtifact.get("path"), null);
                            if (rel != null) {
                                nativePath = baseDir.resolve(rel);
                            }
                        }
                    }
                }
                if (downloadsObj == null && artifactPath == null && !name.isEmpty()) {
                    artifactPath = baseDir.resolve(mavenToPath(name, null));
                    if (name.contains(":natives-")) {
                        nativePath = artifactPath;
                    }
                }

                if (artifactPath != null) {
                    resolvedJars.add(artifactPath);
                }
                if (nativePath != null) {
                    nativeJars.add(nativePath);
                }
                entries.add(new LibraryEntry(name, artifactPath, nativePath));
            }
        }

        return new VersionManifest(
                id,
                mainClass,
                assetIndexId,
                List.copyOf(entries),
                List.copyOf(resolvedJars),
                List.copyOf(nativeJars)
        );
    }

    public static List<Path> extractNatives(List<Path> nativeJars, Path nativesDir) throws IOException {
        if (nativeJars == null || nativeJars.isEmpty() || nativesDir == null) {
            return List.of();
        }
        Files.createDirectories(nativesDir);
        List<Path> extracted = new ArrayList<>();
        for (Path jarPath : nativeJars) {
            if (jarPath == null || !Files.isRegularFile(jarPath)) {
                continue;
            }
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String entryName = entry.getName();
                    if (entryName.startsWith("META-INF/")) {
                        continue;
                    }
                    if (entryName.endsWith(".so") || entryName.endsWith(".dll") || entryName.endsWith(".dylib") || entryName.endsWith(".jnilib")) {
                        String fileName = Path.of(entryName).getFileName().toString();
                        Path out = nativesDir.resolve(fileName);
                        try (InputStream in = jar.getInputStream(entry)) {
                            Files.copy(in, out, StandardCopyOption.REPLACE_EXISTING);
                        }
                        extracted.add(out);
                    }
                }
            }
        }
        if (!extracted.isEmpty()) {
            String absNatives = nativesDir.toAbsolutePath().toString();
            System.setProperty("org.lwjgl.librarypath", absNatives);
            System.setProperty("java.library.path", absNatives + System.getProperty("path.separator", ":") + System.getProperty("java.library.path", ""));
        }
        return List.copyOf(extracted);
    }

    public static String currentOsName() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.contains("win")) {
            return "windows";
        }
        if (os.contains("mac") || os.contains("darwin")) {
            return "osx";
        }
        return "linux";
    }

    private static boolean matchesOsRules(Object rulesObj, String targetOs) {
        if (!(rulesObj instanceof List<?> rules) || rules.isEmpty()) {
            return true;
        }
        boolean allowed = false;
        for (Object ruleObj : rules) {
            if (!(ruleObj instanceof Map<?, ?> rule)) {
                continue;
            }
            String action = asString(rule.get("action"), "allow");
            boolean applies = true;
            if (rule.get("os") instanceof Map<?, ?> osMap) {
                String ruleOs = asString(osMap.get("name"), null);
                if (ruleOs != null && !ruleOs.equalsIgnoreCase(targetOs)) {
                    applies = false;
                }
            }
            if (applies) {
                allowed = action.equals("allow");
            }
        }
        return allowed;
    }

    public static String mavenToPath(String coords, String classifier) {
        String[] parts = coords.split(":");
        if (parts.length < 3) {
            return coords;
        }
        String group = parts[0].replace('.', '/');
        String artifact = parts[1];
        String version = parts[2];
        String cls = classifier;
        if (cls == null && parts.length >= 4) {
            cls = parts[3];
        }
        String suffix = (cls != null && !cls.isEmpty()) ? "-" + cls : "";
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + suffix + ".jar";
    }

    private static String asString(Object val, String fallback) {
        return val instanceof String s ? s : fallback;
    }
}
