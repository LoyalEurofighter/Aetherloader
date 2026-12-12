package aether.core.memory;

import net.minecraft.resources.ResourceLocation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

public final class MemoryDeduplicator {

    public record Stats(long stringRequests, long uniqueStrings, long mapRequests, long uniqueMaps) {}

    private static final MemoryDeduplicator INSTANCE = new MemoryDeduplicator();

    private final ConcurrentHashMap<String, String> strings = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, ResourceLocation> locations = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Map<String, String>, Map<String, String>> propertyMaps = new ConcurrentHashMap<>();
    private final AtomicLong stringRequests = new AtomicLong();
    private final AtomicLong mapRequests = new AtomicLong();

    public MemoryDeduplicator() {}

    public static MemoryDeduplicator get() {
        return INSTANCE;
    }

    public String internString(String value) {
        if (value == null) {
            return null;
        }
        stringRequests.incrementAndGet();
        return strings.computeIfAbsent(value, s -> s);
    }

    public ResourceLocation internLocation(String namespace, String path) {
        String ns = internString(namespace);
        String p = internString(path);
        String key = ns + ":" + p;
        return locations.computeIfAbsent(key, _ -> ResourceLocation.of(ns, p));
    }

    public ResourceLocation internLocation(ResourceLocation location) {
        if (location == null) {
            return null;
        }
        return internLocation(location.getNamespace(), location.getPath());
    }

    public Map<String, String> internPropertyMap(Map<String, String> properties) {
        if (properties == null || properties.isEmpty()) {
            mapRequests.incrementAndGet();
            return Map.of();
        }
        mapRequests.incrementAndGet();
        Map<String, String> canonical = new LinkedHashMap<>(properties.size());
        for (Map.Entry<String, String> entry : properties.entrySet()) {
            canonical.put(internString(entry.getKey()), internString(entry.getValue()));
        }
        Map<String, String> unmodifiable = Collections.unmodifiableMap(canonical);
        return propertyMaps.computeIfAbsent(unmodifiable, m -> m);
    }

    public Stats stats() {
        return new Stats(stringRequests.get(), strings.size(), mapRequests.get(), propertyMaps.size());
    }

    public void reset() {
        strings.clear();
        locations.clear();
        propertyMaps.clear();
        stringRequests.set(0);
        mapRequests.set(0);
    }
}
