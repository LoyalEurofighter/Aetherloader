package aether.core.discovery;

import aether.core.json.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class JarInJarExtractor {

    private JarInJarExtractor() {}

    public static List<Path> extractNestedJars(Path parentJar, Path extractRoot) throws IOException {
        List<Path> extracted = new ArrayList<>();
        extractRecursive(parentJar, extractRoot, extracted, 0);
        return List.copyOf(extracted);
    }

    private static void extractRecursive(Path jarPath, Path extractRoot, List<Path> out, int depth) throws IOException {
        if (depth > 4 || !Files.isRegularFile(jarPath)) {
            return;
        }
        List<String> nestedPaths = new ArrayList<>();
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            JarEntry fabricJson = jar.getJarEntry("fabric.mod.json");
            if (fabricJson != null) {
                Map<String, Object> root = JsonParser.parseObject(readString(jar, fabricJson));
                if (root.get("jars") instanceof List<?> jarsList) {
                    for (Object item : jarsList) {
                        if (item instanceof Map<?, ?> m && m.get("file") instanceof String file) {
                            nestedPaths.add(file);
                        }
                    }
                }
            }
            JarEntry forgeJarJar = jar.getJarEntry("META-INF/jarjar/metadata.json");
            if (forgeJarJar != null) {
                Map<String, Object> root = JsonParser.parseObject(readString(jar, forgeJarJar));
                if (root.get("jars") instanceof List<?> jarsList) {
                    for (Object item : jarsList) {
                        if (item instanceof Map<?, ?> m && m.get("path") instanceof String path) {
                            nestedPaths.add(path);
                        }
                    }
                }
            }

            if (nestedPaths.isEmpty()) {
                return;
            }
            Files.createDirectories(extractRoot);
            for (String relPath : nestedPaths) {
                JarEntry nestedEntry = jar.getJarEntry(relPath);
                if (nestedEntry == null || nestedEntry.isDirectory()) {
                    continue;
                }
                String fileName = Path.of(relPath).getFileName().toString();
                Path dest = extractRoot.resolve(fileName);
                try (InputStream in = jar.getInputStream(nestedEntry)) {
                    Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
                }
                out.add(dest);
                extractRecursive(dest, extractRoot, out, depth + 1);
            }
        }
    }

    private static String readString(JarFile jar, JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
