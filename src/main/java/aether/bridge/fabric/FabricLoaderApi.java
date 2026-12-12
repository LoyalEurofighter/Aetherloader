package aether.bridge.fabric;

import aether.core.mixin.MixinEngine;
import aether.runtime.HybridEventBus;
import aether.runtime.UnifiedRegistry;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public final class FabricLoaderApi {

    private static final FabricLoaderApi INSTANCE = new FabricLoaderApi();

    private final Set<String> loadedModIds = ConcurrentHashMap.newKeySet();
    private UnifiedRegistry registry;
    private HybridEventBus eventBus;
    private MixinEngine mixinEngine;

    private FabricLoaderApi() {}

    public static FabricLoaderApi getInstance() {
        return INSTANCE;
    }

    public void attachRuntime(UnifiedRegistry registry, HybridEventBus eventBus, MixinEngine mixinEngine) {
        this.registry = registry;
        this.eventBus = eventBus;
        this.mixinEngine = mixinEngine;
        this.loadedModIds.clear();
    }

    public MixinEngine mixinEngine() {
        return mixinEngine;
    }

    public void markModLoaded(String modId) {
        loadedModIds.add(modId);
    }

    public boolean isModLoaded(String modId) {
        return loadedModIds.contains(modId);
    }

    public UnifiedRegistry registry() {
        return registry;
    }

    public HybridEventBus eventBus() {
        return eventBus;
    }
}
