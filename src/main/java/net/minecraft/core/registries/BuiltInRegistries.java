package net.minecraft.core.registries;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class BuiltInRegistries {

    private static final ConcurrentHashMap<ResourceLocation, Registry<?>> REGISTRIES = new ConcurrentHashMap<>();

    public static final Registry<Object> BLOCK = create("block");
    public static final Registry<Object> ITEM = create("item");
    public static final Registry<Object> ENTITY_TYPE = create("entity_type");
    public static final Registry<Object> BLOCK_ENTITY_TYPE = create("block_entity_type");
    public static final Registry<Object> SOUND_EVENT = create("sound_event");
    public static final Registry<Object> FLUID = create("fluid");
    public static final Registry<Object> RECIPE_TYPE = create("recipe_type");
    public static final Registry<Object> CREATIVE_MODE_TAB = create("creative_mode_tab");

    private BuiltInRegistries() {}

    private static <T> Registry<T> create(String name) {
        ResourceLocation id = ResourceLocation.of("minecraft", name);
        ResourceKey<Registry<T>> key = ResourceKey.createRegistryKey(id);
        Registry<T> registry = new Registry<>(key);
        REGISTRIES.put(id, registry);
        return registry;
    }

    public static void bootStrap() {
    }

    public static Registry<?> byLocation(ResourceLocation id) {
        return id == null ? null : REGISTRIES.get(id);
    }

    public static Map<ResourceLocation, Registry<?>> allRegistries() {
        return Map.copyOf(REGISTRIES);
    }

    public static void freezeAll() {
        for (Registry<?> registry : List.copyOf(REGISTRIES.values())) {
            registry.freeze();
        }
    }

    public static void unfreezeAll() {
        for (Registry<?> registry : List.copyOf(REGISTRIES.values())) {
            registry.unfreeze();
        }
    }
}
