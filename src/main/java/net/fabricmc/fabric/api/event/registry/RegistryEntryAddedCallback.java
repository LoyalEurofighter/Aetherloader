package net.fabricmc.fabric.api.event.registry;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;

import java.util.concurrent.ConcurrentHashMap;

@FunctionalInterface
public interface RegistryEntryAddedCallback<T> {

    void onEntryAdded(int rawId, ResourceLocation id, T object);

    final class Holder {
        private static final ConcurrentHashMap<Registry<?>, Event<RegistryEntryAddedCallback<?>>> EVENTS =
                new ConcurrentHashMap<>();

        private Holder() {}
    }

    @SuppressWarnings("unchecked")
    static <T> Event<RegistryEntryAddedCallback<T>> event(Registry<T> registry) {
        Event<?> event = Holder.EVENTS.computeIfAbsent(registry, reg -> {
            Event<RegistryEntryAddedCallback<T>> created = EventFactory.createArrayBacked(
                    RegistryEntryAddedCallback.class,
                    listeners -> (rawId, id, object) -> {
                        for (RegistryEntryAddedCallback<T> listener : listeners) {
                            listener.onEntryAdded(rawId, id, object);
                        }
                    });
            ((Registry<T>) reg).addEntryListener((rawId, id, value) -> created.invoker().onEntryAdded(rawId, id, value));
            return (Event<RegistryEntryAddedCallback<?>>) (Event<?>) created;
        });
        return (Event<RegistryEntryAddedCallback<T>>) (Event<?>) event;
    }
}
