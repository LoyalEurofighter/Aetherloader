package net.fabricmc.loader.api;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;

import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class FabricLoader {

    private static final FabricLoader INSTANCE = new FabricLoader();

    private final ConcurrentHashMap<String, ModContainer> mods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<EntrypointContainer<?>>> entrypoints = new ConcurrentHashMap<>();
    private volatile EnvType environmentType = EnvType.CLIENT;
    private volatile Path gameDir = Path.of(".");
    private volatile Path configDir = Path.of("config");

    private FabricLoader() {}

    public static FabricLoader getInstance() {
        return INSTANCE;
    }

    public void reset(EnvType envType) {
        this.environmentType = envType;
        this.mods.clear();
        this.entrypoints.clear();
    }

    public void setDirectories(Path gameDir, Path configDir) {
        if (gameDir != null) {
            this.gameDir = gameDir;
        }
        if (configDir != null) {
            this.configDir = configDir;
        }
    }

    public void registerMod(String id, String name, String version) {
        registerMod(id, name, version, null);
    }

    public void registerMod(String id, String name, String version, Path jarPath) {
        ModMetadata meta = new ModMetadata() {
            @Override public String getId() { return id; }
            @Override public String getName() { return name; }
            @Override public String getVersionString() { return version; }
        };
        ModContainer container = new ModContainer() {
            @Override
            public ModMetadata getMetadata() {
                return meta;
            }

            @Override
            public List<Path> getRootPaths() {
                if (jarPath == null || !Files.exists(jarPath)) {
                    return List.of();
                }
                if (Files.isDirectory(jarPath)) {
                    return List.of(jarPath);
                }
                try {
                    FileSystem fs = FileSystems.newFileSystem(jarPath);
                    return List.of(fs.getPath("/"));
                } catch (IOException e) {
                    return List.of();
                }
            }
        };
        mods.put(id, container);
    }

    public <T> void registerEntrypoint(String key, T instance, ModContainer provider) {
        EntrypointContainer<T> container = new EntrypointContainer<>() {
            @Override public T getEntrypoint() { return instance; }
            @Override public ModContainer getProvider() { return provider; }
        };
        entrypoints.computeIfAbsent(key, _ -> new CopyOnWriteArrayList<>()).add(container);
    }

    @SuppressWarnings("unchecked")
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        List<EntrypointContainer<?>> list = entrypoints.get(key);
        if (list == null) {
            return List.of();
        }
        return list.stream()
                .filter(c -> type.isInstance(c.getEntrypoint()))
                .map(c -> (EntrypointContainer<T>) c)
                .toList();
    }

    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        return getEntrypointContainers(key, type).stream()
                .map(EntrypointContainer::getEntrypoint)
                .toList();
    }

    public boolean isModLoaded(String modId) {
        return mods.containsKey(modId);
    }

    public Optional<ModContainer> getModContainer(String modId) {
        return Optional.ofNullable(mods.get(modId));
    }

    public Collection<ModContainer> getAllMods() {
        return Collections.unmodifiableCollection(mods.values());
    }

    public EnvType getEnvironmentType() {
        return environmentType;
    }

    public Path getGameDir() {
        return gameDir;
    }

    public Path getConfigDir() {
        return configDir;
    }
}
