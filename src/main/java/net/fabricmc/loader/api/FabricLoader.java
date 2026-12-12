package net.fabricmc.loader.api;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.metadata.ModMetadata;

import java.util.Collection;
import java.util.Collections;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class FabricLoader {

    private static final FabricLoader INSTANCE = new FabricLoader();

    private final ConcurrentHashMap<String, ModContainer> mods = new ConcurrentHashMap<>();
    private volatile EnvType environmentType = EnvType.CLIENT;

    private FabricLoader() {}

    public static FabricLoader getInstance() {
        return INSTANCE;
    }

    public void reset(EnvType envType) {
        this.environmentType = envType;
        this.mods.clear();
    }

    public void registerMod(String id, String name, String version) {
        ModMetadata meta = new ModMetadata() {
            @Override public String getId() { return id; }
            @Override public String getName() { return name; }
            @Override public String getVersionString() { return version; }
        };
        mods.put(id, () -> meta);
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
}
