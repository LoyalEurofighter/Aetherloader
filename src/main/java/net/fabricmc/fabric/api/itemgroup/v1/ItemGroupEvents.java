package net.fabricmc.fabric.api.itemgroup.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.resources.ResourceKey;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

public final class ItemGroupEvents {

    @FunctionalInterface
    public interface ModifyEntries {
        void modifyEntries(FabricItemGroupEntries entries);
    }

    public static final class FabricItemGroupEntries {
        private final List<Object> items = new ArrayList<>();

        public void add(Object item) {
            items.add(item);
        }

        public void addAfter(Object after, Object... added) {
            int idx = items.indexOf(after);
            int insertAt = idx >= 0 ? idx + 1 : items.size();
            for (Object item : added) {
                items.add(insertAt++, item);
            }
        }

        public List<Object> entries() {
            return Collections.unmodifiableList(items);
        }
    }

    private static final ConcurrentHashMap<ResourceKey<?>, Event<ModifyEntries>> TAB_EVENTS = new ConcurrentHashMap<>();

    private ItemGroupEvents() {}

    public static Event<ModifyEntries> modifyEntriesEvent(ResourceKey<?> itemGroupKey) {
        return TAB_EVENTS.computeIfAbsent(itemGroupKey, _ -> EventFactory.createArrayBacked(
                ModifyEntries.class,
                listeners -> entries -> {
                    for (ModifyEntries listener : listeners) {
                        listener.modifyEntries(entries);
                    }
                }));
    }

    public static List<Object> buildEntries(ResourceKey<?> itemGroupKey) {
        FabricItemGroupEntries entries = new FabricItemGroupEntries();
        modifyEntriesEvent(itemGroupKey).invoker().modifyEntries(entries);
        return entries.entries();
    }
}
