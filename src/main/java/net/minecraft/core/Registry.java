package net.minecraft.core;

import aether.runtime.UnifiedRegistry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public class Registry<T> implements Iterable<T> {

    @FunctionalInterface
    public interface EntryAddedListener<T> {
        void onEntryAdded(int rawId, ResourceLocation id, T entry);
    }

    private static final UnifiedRegistry GLOBAL_UNIFIED = new UnifiedRegistry();

    private final ResourceKey<Registry<T>> registryKey;
    private final ConcurrentHashMap<ResourceLocation, T> byId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<T, ResourceLocation> byValue = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ResourceLocation, Integer> rawIds = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<EntryAddedListener<T>> addListeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger nextRawId = new AtomicInteger();
    private volatile boolean frozen;

    public Registry(ResourceKey<Registry<T>> registryKey) {
        this.registryKey = registryKey;
    }

    public static <V, T extends V> T register(Registry<V> registry, ResourceLocation id, T value) {
        return registry.registerEntry(id, value);
    }

    public static <V, T extends V> T register(Registry<V> registry, String id, T value) {
        return registry.registerEntry(ResourceLocation.parse(id), value);
    }

    public static <V, T extends V> T register(Registry<V> registry, ResourceKey<V> key, T value) {
        return registry.registerEntry(key.location(), value);
    }

    public T get(ResourceLocation id) {
        return id == null ? null : byId.get(id);
    }

    public Optional<T> getOptional(ResourceLocation id) {
        return Optional.ofNullable(get(id));
    }

    public ResourceLocation getKey(T value) {
        return value == null ? null : byValue.get(value);
    }

    public boolean containsKey(ResourceLocation id) {
        return id != null && byId.containsKey(id);
    }

    public Set<ResourceLocation> keySet() {
        return Collections.unmodifiableSet(byId.keySet());
    }

    public Set<Map.Entry<ResourceLocation, T>> entrySet() {
        return Collections.unmodifiableSet(byId.entrySet());
    }

    public int getId(T value) {
        ResourceLocation key = getKey(value);
        if (key == null) {
            return -1;
        }
        return rawIds.getOrDefault(key, -1);
    }

    public ResourceKey<Registry<T>> key() {
        return registryKey;
    }

    public boolean isFrozen() {
        return frozen;
    }

    public Registry<T> freeze() {
        this.frozen = true;
        return this;
    }

    public Registry<T> unfreeze() {
        this.frozen = false;
        return this;
    }

    public int size() {
        return byId.size();
    }

    public void addEntryListener(EntryAddedListener<T> listener) {
        addListeners.add(listener);
    }

    public static UnifiedRegistry unifiedBacking() {
        return GLOBAL_UNIFIED;
    }

    @Override
    public Iterator<T> iterator() {
        return Collections.unmodifiableCollection(byId.values()).iterator();
    }

    protected <S extends T> S registerEntry(ResourceLocation id, S value) {
        if (frozen) {
            throw new IllegalStateException("Registry is already frozen: " + registryKey.location() + " (key=" + id + ")");
        }
        if (id == null || value == null) {
            throw new IllegalArgumentException("Registry key and value must not be null");
        }
        if (byId.putIfAbsent(id, value) != null) {
            throw new IllegalStateException("Duplicate registration in " + registryKey.location() + ": " + id);
        }
        byValue.put(value, id);
        int rawId = nextRawId.getAndIncrement();
        rawIds.put(id, rawId);
        GLOBAL_UNIFIED.register(registryKey.location() + "/" + id, value);
        for (EntryAddedListener<T> listener : addListeners) {
            listener.onEntryAdded(rawId, id, value);
        }
        return value;
    }
}
