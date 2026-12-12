package aether.runtime;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class UnifiedRegistry {

    private final ConcurrentHashMap<String, Object> entries = new ConcurrentHashMap<>();

    public void register(String namespacedId, Object value) {
        if (entries.putIfAbsent(namespacedId, value) != null) {
            throw new IllegalStateException("Duplicate registry key: " + namespacedId);
        }
    }

    public Object get(String namespacedId) {
        return entries.get(namespacedId);
    }

    public Map<String, Object> snapshot() {
        return Collections.unmodifiableMap(entries);
    }

    public int size() {
        return entries.size();
    }
}
