package aether.runtime;

import aether.core.discovery.ModMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

public final class UnifiedResourceMerger {

    private final ConcurrentHashMap<String, byte[]> resources = new ConcurrentHashMap<>();

    public void indexFromMods(List<ModMetadata> mods) throws IOException {
        for (ModMetadata mod : mods) {
            try (JarFile jar = new JarFile(mod.jarPath().toFile())) {
                Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    JarEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    if (name.startsWith("assets/") || name.startsWith("data/")) {
                        try (InputStream in = jar.getInputStream(entry)) {
                            resources.put(name, in.readAllBytes());
                        }
                    }
                }
            }
        }
    }

    public byte[] getResource(String path) {
        return resources.get(path);
    }

    public Set<String> listPaths(String prefix) {
        return resources.keySet().stream()
                .filter(k -> k.startsWith(prefix))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public int size() {
        return resources.size();
    }
}
