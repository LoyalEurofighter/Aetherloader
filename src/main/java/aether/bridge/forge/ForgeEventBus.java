package aether.bridge.forge;

import aether.runtime.HybridEventBus;
import aether.runtime.UnifiedRegistry;

import java.util.function.Consumer;

public final class ForgeEventBus {

    private static final ForgeEventBus INSTANCE = new ForgeEventBus();

    private HybridEventBus hybridBus;
    private UnifiedRegistry registry;

    private ForgeEventBus() {}

    public static ForgeEventBus get() {
        return INSTANCE;
    }

    public void attachRuntime(UnifiedRegistry registry, HybridEventBus hybridBus) {
        this.registry = registry;
        this.hybridBus = hybridBus;
    }

    public <T> void addListener(Class<T> eventType, Consumer<T> listener) {
        hybridBus.subscribe(eventType, listener);
    }

    public <T> void post(T event) {
        hybridBus.post(event);
    }

    public UnifiedRegistry registry() {
        return registry;
    }
}
