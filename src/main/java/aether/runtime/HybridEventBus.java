package aether.runtime;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class HybridEventBus {

    private final ConcurrentHashMap<Class<?>, CopyOnWriteArrayList<Consumer<Object>>> listeners = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> void subscribe(Class<T> eventType, Consumer<T> handler) {
        listeners
                .computeIfAbsent(eventType, _ -> new CopyOnWriteArrayList<>())
                .add(event -> handler.accept((T) event));
    }

    public <T> void post(T event) {
        if (event == null) {
            return;
        }
        Class<?> current = event.getClass();
        while (current != null && current != Object.class) {
            List<Consumer<Object>> handlers = listeners.get(current);
            if (handlers != null) {
                for (Consumer<Object> handler : handlers) {
                    handler.accept(event);
                }
            }
            current = current.getSuperclass();
        }
    }
}
