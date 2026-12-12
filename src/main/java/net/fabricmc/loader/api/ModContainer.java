package net.fabricmc.loader.api;

import net.fabricmc.loader.api.metadata.ModMetadata;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

public interface ModContainer {
    ModMetadata getMetadata();

    default List<Path> getRootPaths() {
        return List.of();
    }

    default Optional<Path> findPath(String... paths) {
        String joined = String.join("/", paths);
        for (Path root : getRootPaths()) {
            Path resolved = root.resolve(joined);
            if (java.nio.file.Files.exists(resolved)) {
                return Optional.of(resolved);
            }
        }
        return Optional.empty();
    }
}
