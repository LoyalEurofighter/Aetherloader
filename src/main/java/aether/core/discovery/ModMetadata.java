package aether.core.discovery;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record ModMetadata(
        String id,
        String name,
        String version,
        ModType type,
        Path jarPath,
        List<String> entrypoints,
        List<String> dependencies,
        List<String> mixinConfigs,
        Map<String, String> dependencyRanges,
        Map<String, String> breaksRanges,
        Map<String, String> conflictsRanges,
        Map<String, String> languageAdapters,
        boolean nestedJar
) {
    public ModMetadata(
            String id,
            String name,
            String version,
            ModType type,
            Path jarPath,
            List<String> entrypoints,
            List<String> dependencies,
            List<String> mixinConfigs
    ) {
        this(id, name, version, type, jarPath, entrypoints, dependencies, mixinConfigs, Map.of(), Map.of(), Map.of(), Map.of(), false);
    }
}
