package net.minecraftforge.common.capabilities;

import java.util.concurrent.ConcurrentHashMap;

public final class CapabilityManager {

    private static final ConcurrentHashMap<String, Capability<?>> CAPABILITIES = new ConcurrentHashMap<>();

    private CapabilityManager() {}

    @SuppressWarnings("unchecked")
    public static <T> Capability<T> get(CapabilityToken<T> token) {
        String typeName = token.getTypeName();
        return (Capability<T>) CAPABILITIES.computeIfAbsent(typeName, Capability::new);
    }

    public static Capability<?> getOrCreateByName(String name) {
        return CAPABILITIES.computeIfAbsent(name, Capability::new);
    }
}
