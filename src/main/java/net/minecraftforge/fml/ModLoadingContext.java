package net.minecraftforge.fml;

import net.minecraftforge.fml.config.ModConfig;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class ModLoadingContext {

    private static final ModLoadingContext INSTANCE = new ModLoadingContext();

    private volatile String activeNamespace = "minecraft";
    private final CopyOnWriteArrayList<ModConfig> registeredConfigs = new CopyOnWriteArrayList<>();

    private ModLoadingContext() {}

    public static ModLoadingContext get() {
        return INSTANCE;
    }

    public String getActiveNamespace() {
        return activeNamespace;
    }

    public void setActiveNamespace(String modId) {
        this.activeNamespace = modId != null ? modId : "minecraft";
    }

    public ModConfig registerConfig(ModConfig.Type type) {
        ModConfig cfg = new ModConfig(type, activeNamespace);
        registeredConfigs.add(cfg);
        return cfg;
    }

    public void registerConfig(ModConfig.Type type, ModConfig config) {
        registeredConfigs.add(config);
    }

    public List<ModConfig> getRegisteredConfigs() {
        return Collections.unmodifiableList(registeredConfigs);
    }

    public void reset() {
        activeNamespace = "minecraft";
        registeredConfigs.clear();
    }
}
