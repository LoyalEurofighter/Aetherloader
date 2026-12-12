package net.minecraftforge.registries;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class ForgeRegistries {

    public static final IForgeRegistry<Object> BLOCKS = IForgeRegistry.wrap(BuiltInRegistries.BLOCK);
    public static final IForgeRegistry<Object> ITEMS = IForgeRegistry.wrap(BuiltInRegistries.ITEM);
    public static final IForgeRegistry<Object> ENTITY_TYPES = IForgeRegistry.wrap(BuiltInRegistries.ENTITY_TYPE);
    public static final IForgeRegistry<Object> BLOCK_ENTITY_TYPES = IForgeRegistry.wrap(BuiltInRegistries.BLOCK_ENTITY_TYPE);
    public static final IForgeRegistry<Object> SOUND_EVENTS = IForgeRegistry.wrap(BuiltInRegistries.SOUND_EVENT);
    public static final IForgeRegistry<Object> FLUIDS = IForgeRegistry.wrap(BuiltInRegistries.FLUID);
    public static final IForgeRegistry<Object> RECIPE_TYPES = IForgeRegistry.wrap(BuiltInRegistries.RECIPE_TYPE);

    public static final class Keys {
        public static final ResourceKey<Registry<Object>> BLOCKS = BuiltInRegistries.BLOCK.key();
        public static final ResourceKey<Registry<Object>> ITEMS = BuiltInRegistries.ITEM.key();
        public static final ResourceKey<Registry<Object>> ENTITY_TYPES = BuiltInRegistries.ENTITY_TYPE.key();
        public static final ResourceKey<Registry<Object>> BLOCK_ENTITY_TYPES = BuiltInRegistries.BLOCK_ENTITY_TYPE.key();
        public static final ResourceKey<Registry<Object>> SOUND_EVENTS = BuiltInRegistries.SOUND_EVENT.key();
        public static final ResourceKey<Registry<Object>> FLUIDS = BuiltInRegistries.FLUID.key();
        public static final ResourceKey<Registry<Object>> RECIPE_TYPES = BuiltInRegistries.RECIPE_TYPE.key();

        private Keys() {}
    }

    private static final Map<ResourceLocation, IForgeRegistry<?>> BY_KEY = new ConcurrentHashMap<>();

    static {
        registerMapping(BuiltInRegistries.BLOCK.key().location(), BLOCKS);
        registerMapping(BuiltInRegistries.ITEM.key().location(), ITEMS);
        registerMapping(BuiltInRegistries.ENTITY_TYPE.key().location(), ENTITY_TYPES);
        registerMapping(BuiltInRegistries.BLOCK_ENTITY_TYPE.key().location(), BLOCK_ENTITY_TYPES);
        registerMapping(BuiltInRegistries.SOUND_EVENT.key().location(), SOUND_EVENTS);
        registerMapping(BuiltInRegistries.FLUID.key().location(), FLUIDS);
        registerMapping(BuiltInRegistries.RECIPE_TYPE.key().location(), RECIPE_TYPES);
    }

    private ForgeRegistries() {}

    private static void registerMapping(ResourceLocation id, IForgeRegistry<?> registry) {
        BY_KEY.put(id, registry);
    }

    @SuppressWarnings("unchecked")
    public static <V> IForgeRegistry<V> getRegistry(ResourceKey<? extends Registry<V>> key) {
        if (key == null) {
            return null;
        }
        return (IForgeRegistry<V>) BY_KEY.get(key.location());
    }

    public static IForgeRegistry<?> resolveByName(String registryName) {
        if (registryName == null || registryName.isEmpty()) {
            return null;
        }
        return switch (registryName) {
            case "blocks", "block", "minecraft:block" -> BLOCKS;
            case "items", "item", "minecraft:item" -> ITEMS;
            case "entity_types", "entity_type", "minecraft:entity_type" -> ENTITY_TYPES;
            case "block_entity_types", "block_entity_type", "minecraft:block_entity_type" -> BLOCK_ENTITY_TYPES;
            case "sound_events", "sound_event", "minecraft:sound_event" -> SOUND_EVENTS;
            case "fluids", "fluid", "minecraft:fluid" -> FLUIDS;
            case "recipe_types", "recipe_type", "minecraft:recipe_type" -> RECIPE_TYPES;
            default -> {
                ResourceLocation parsed = ResourceLocation.tryParse(registryName);
                yield parsed != null ? BY_KEY.get(parsed) : null;
            }
        };
    }
}
