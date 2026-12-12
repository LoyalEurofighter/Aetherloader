package aether.runtime;

import aether.core.discovery.ModMetadata;
import aether.core.json.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class UnifiedResourceMerger {

    public record PackEntry(String id, Path source, int priority, Map<String, byte[]> files) {}

    private final ConcurrentHashMap<String, byte[]> resources = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<PackEntry> packs = new CopyOnWriteArrayList<>();

    public void indexFromMods(List<ModMetadata> mods) throws IOException {
        int priority = 100;
        for (ModMetadata mod : mods) {
            addPack(mod.id(), mod.jarPath(), priority++);
        }
    }

    public void addPack(String id, Path jarOrDir, int priority) throws IOException {
        Map<String, byte[]> packFiles = loadPackFiles(jarOrDir);
        packs.removeIf(p -> p.id().equals(id));
        packs.add(new PackEntry(id, jarOrDir, priority, Collections.unmodifiableMap(packFiles)));
        rebuildFlatIndex();
    }

    public List<PackEntry> orderedPacks() {
        List<PackEntry> sorted = new ArrayList<>(packs);
        sorted.sort(Comparator.comparingInt(PackEntry::priority));
        return Collections.unmodifiableList(sorted);
    }

    public byte[] getResource(String path) {
        if (isLangJsonPath(path)) {
            byte[] merged = buildMergedLangBytes(path);
            if (merged != null) {
                return merged;
            }
        }
        if (isTagJsonPath(path)) {
            byte[] merged = buildMergedTagBytes(path);
            if (merged != null) {
                return merged;
            }
        }
        return resources.get(path);
    }

    public Map<String, String> getMergedLang(String namespace, String locale) {
        String path = "assets/" + namespace + "/lang/" + locale + ".json";
        Map<String, String> merged = new LinkedHashMap<>();
        for (PackEntry pack : orderedPacks()) {
            byte[] bytes = pack.files().get(path);
            if (bytes == null) {
                continue;
            }
            Map<String, Object> parsed = JsonParser.parseObject(new String(bytes, StandardCharsets.UTF_8));
            for (Map.Entry<String, Object> entry : parsed.entrySet()) {
                if (entry.getValue() != null) {
                    merged.put(entry.getKey(), String.valueOf(entry.getValue()));
                }
            }
        }
        return Collections.unmodifiableMap(merged);
    }

    public List<String> getMergedTag(String namespace, String tagPath) {
        String normalized = tagPath.endsWith(".json") ? tagPath : tagPath + ".json";
        String path = "data/" + namespace + "/tags/" + normalized;
        return getMergedTagByFullPath(path);
    }

    public Set<String> listPaths(String prefix) {
        return resources.keySet().stream()
                .filter(k -> k.startsWith(prefix))
                .collect(Collectors.toUnmodifiableSet());
    }

    public int size() {
        return resources.size();
    }

    public void reload() throws IOException {
        List<PackEntry> current = new ArrayList<>(packs);
        packs.clear();
        for (PackEntry entry : current) {
            if (entry.source() != null && Files.exists(entry.source())) {
                addPack(entry.id(), entry.source(), entry.priority());
            } else {
                packs.add(entry);
            }
        }
        rebuildFlatIndex();
    }

    private void rebuildFlatIndex() {
        resources.clear();
        for (PackEntry pack : orderedPacks()) {
            resources.putAll(pack.files());
        }
    }

    private Map<String, byte[]> loadPackFiles(Path jarOrDir) throws IOException {
        Map<String, byte[]> collected = new ConcurrentHashMap<>();
        if (Files.isDirectory(jarOrDir)) {
            try (Stream<Path> walk = Files.walk(jarOrDir)) {
                List<Path> files = walk.filter(Files::isRegularFile).toList();
                for (Path file : files) {
                    String rel = jarOrDir.relativize(file).toString().replace('\\', '/');
                    if (isPackResourcePath(rel)) {
                        collected.put(rel, Files.readAllBytes(file));
                    }
                }
            }
            return collected;
        }
        try (JarFile jar = new JarFile(jarOrDir.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (isPackResourcePath(name)) {
                    try (InputStream in = jar.getInputStream(entry)) {
                        collected.put(name, in.readAllBytes());
                    }
                }
            }
        }
        return collected;
    }

    private static boolean isPackResourcePath(String path) {
        return path.startsWith("assets/") || path.startsWith("data/") || "pack.mcmeta".equals(path);
    }

    private static boolean isLangJsonPath(String path) {
        if (!path.startsWith("assets/") || !path.endsWith(".json")) {
            return false;
        }
        int firstSlash = path.indexOf('/');
        int secondSlash = path.indexOf('/', firstSlash + 1);
        return secondSlash > 0 && path.startsWith("/lang/", secondSlash);
    }

    private static boolean isTagJsonPath(String path) {
        if (!path.startsWith("data/") || !path.endsWith(".json")) {
            return false;
        }
        int firstSlash = path.indexOf('/');
        int secondSlash = path.indexOf('/', firstSlash + 1);
        return secondSlash > 0 && path.startsWith("/tags/", secondSlash);
    }

    private byte[] buildMergedLangBytes(String fullPath) {
        Map<String, String> merged = new TreeMap<>();
        boolean found = false;
        for (PackEntry pack : orderedPacks()) {
            byte[] bytes = pack.files().get(fullPath);
            if (bytes == null) {
                continue;
            }
            found = true;
            Map<String, Object> parsed = JsonParser.parseObject(new String(bytes, StandardCharsets.UTF_8));
            for (Map.Entry<String, Object> entry : parsed.entrySet()) {
                if (entry.getValue() != null) {
                    merged.put(entry.getKey(), String.valueOf(entry.getValue()));
                }
            }
        }
        if (!found) {
            return null;
        }
        StringBuilder sb = new StringBuilder("{\n");
        int i = 0;
        for (Map.Entry<String, String> entry : merged.entrySet()) {
            if (i++ > 0) {
                sb.append(",\n");
            }
            sb.append("  \"").append(escapeJson(entry.getKey())).append("\": \"")
              .append(escapeJson(entry.getValue())).append('"');
        }
        sb.append("\n}\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private List<String> getMergedTagByFullPath(String fullPath) {
        LinkedHashSet<String> values = new LinkedHashSet<>();
        for (PackEntry pack : orderedPacks()) {
            byte[] bytes = pack.files().get(fullPath);
            if (bytes == null) {
                continue;
            }
            Map<String, Object> parsed = JsonParser.parseObject(new String(bytes, StandardCharsets.UTF_8));
            if (Boolean.TRUE.equals(parsed.get("replace"))) {
                values.clear();
            }
            Object rawValues = parsed.get("values");
            if (rawValues instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String s) {
                        values.add(s);
                    } else if (item instanceof Map<?, ?> obj && obj.get("id") instanceof String s) {
                        values.add(s);
                    }
                }
            }
        }
        return List.copyOf(values);
    }

    private byte[] buildMergedTagBytes(String fullPath) {
        boolean found = false;
        for (PackEntry pack : orderedPacks()) {
            if (pack.files().containsKey(fullPath)) {
                found = true;
                break;
            }
        }
        if (!found) {
            return null;
        }
        List<String> merged = getMergedTagByFullPath(fullPath);
        StringBuilder sb = new StringBuilder("{\n  \"replace\": false,\n  \"values\": [");
        for (int i = 0; i < merged.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append('"').append(escapeJson(merged.get(i))).append('"');
        }
        sb.append("]\n}\n");
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String escapeJson(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
