package net.minecraft.resources;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public final class ResourceKey<T> {

    private static final ResourceLocation ROOT_KEY = ResourceLocation.of("minecraft", "root");
    private static final ConcurrentHashMap<String, ResourceKey<?>> INTERNED = new ConcurrentHashMap<>();

    private final ResourceLocation registryName;
    private final ResourceLocation location;

    private ResourceKey(ResourceLocation registryName, ResourceLocation location) {
        this.registryName = registryName;
        this.location = location;
    }

    @SuppressWarnings("unchecked")
    public static <T> ResourceKey<net.minecraft.core.Registry<T>> createRegistryKey(ResourceLocation location) {
        String key = ROOT_KEY + "/" + location;
        return (ResourceKey<net.minecraft.core.Registry<T>>) INTERNED.computeIfAbsent(
                key, _ -> new ResourceKey<>(ROOT_KEY, location));
    }

    @SuppressWarnings("unchecked")
    public static <T> ResourceKey<T> create(ResourceKey<? extends net.minecraft.core.Registry<T>> registryKey, ResourceLocation location) {
        String key = registryKey.location() + "/" + location;
        return (ResourceKey<T>) INTERNED.computeIfAbsent(
                key, _ -> new ResourceKey<>(registryKey.location(), location));
    }

    public ResourceLocation registry() {
        return registryName;
    }

    public ResourceLocation location() {
        return location;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof ResourceKey<?> other
                && registryName.equals(other.registryName)
                && location.equals(other.location);
    }

    @Override
    public int hashCode() {
        return Objects.hash(registryName, location);
    }

    @Override
    public String toString() {
        return "ResourceKey[" + registryName + " / " + location + "]";
    }
}
