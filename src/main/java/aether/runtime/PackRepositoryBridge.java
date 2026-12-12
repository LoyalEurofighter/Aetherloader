package aether.runtime;

import aether.core.discovery.ModMetadata;
import aether.core.hooks.MinecraftCoreHooks;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

public final class PackRepositoryBridge {

    private static final PackRepositoryBridge INSTANCE = new PackRepositoryBridge();

    private final UnifiedResourceMerger merger = new UnifiedResourceMerger();
    private final CopyOnWriteArrayList<Runnable> reloadListeners = new CopyOnWriteArrayList<>();

    private PackRepositoryBridge() {}

    public static PackRepositoryBridge get() {
        return INSTANCE;
    }

    public UnifiedResourceMerger merger() {
        return merger;
    }

    public void addPack(String id, Path jarOrDir, int priority) throws IOException {
        merger.addPack(id, jarOrDir, priority);
    }

    public void indexMods(List<ModMetadata> mods) throws IOException {
        merger.indexFromMods(mods);
    }

    public List<String> listPacks() {
        return merger.orderedPacks().stream().map(UnifiedResourceMerger.PackEntry::id).toList();
    }

    public byte[] getResource(String path) {
        return merger.getResource(path);
    }

    public Map<String, String> getMergedLang(String namespace, String locale) {
        return merger.getMergedLang(namespace, locale);
    }

    public List<String> getMergedTag(String namespace, String tagPath) {
        return merger.getMergedTag(namespace, tagPath);
    }

    public Set<String> listPaths(String prefix) {
        return merger.listPaths(prefix);
    }

    public void addReloadListener(Runnable listener) {
        reloadListeners.add(listener);
    }

    public void reload() throws IOException {
        merger.reload();
        MinecraftCoreHooks.onPackRepositoryReload();
        for (Runnable listener : reloadListeners) {
            listener.run();
        }
    }
}
