package aether.core.discovery;

import java.nio.file.Path;
import java.util.List;

public record ModMetadata(
        String id,
        String name,
        String version,
        ModType type,
        Path jarPath,
        List<String> entrypoints,
        List<String> dependencies,
        List<String> mixinConfigs
) {}
