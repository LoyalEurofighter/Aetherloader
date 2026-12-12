package net.minecraftforge.registries;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;

import java.util.Collection;
import java.util.Collections;
import java.util.Set;

public interface IForgeRegistry<V> {

    void register(ResourceLocation key, V value);

    default void register(String key, V value) {
        register(ResourceLocation.parse(key), value);
    }

    V getValue(ResourceLocation key);

    ResourceLocation getKey(V value);

    boolean containsKey(ResourceLocation key);

    Set<ResourceLocation> getKeys();

    Collection<V> getValues();

    ResourceKey<Registry<V>> getRegistryKey();

    static <V> IForgeRegistry<V> wrap(Registry<V> vanillaRegistry) {
        return new IForgeRegistry<>() {
            @Override
            public void register(ResourceLocation key, V value) {
                boolean wasFrozen = vanillaRegistry.isFrozen();
                if (wasFrozen) {
                    vanillaRegistry.unfreeze();
                }
                try {
                    Registry.register(vanillaRegistry, key, value);
                } finally {
                    if (wasFrozen) {
                        vanillaRegistry.freeze();
                    }
                }
            }

            @Override
            public V getValue(ResourceLocation key) {
                return vanillaRegistry.get(key);
            }

            @Override
            public ResourceLocation getKey(V value) {
                return vanillaRegistry.getKey(value);
            }

            @Override
            public boolean containsKey(ResourceLocation key) {
                return vanillaRegistry.containsKey(key);
            }

            @Override
            public Set<ResourceLocation> getKeys() {
                return vanillaRegistry.keySet();
            }

            @Override
            public Collection<V> getValues() {
                return Collections.unmodifiableCollection(vanillaRegistry.entrySet().stream()
                        .map(java.util.Map.Entry::getValue)
                        .toList());
            }

            @Override
            public ResourceKey<Registry<V>> getRegistryKey() {
                return vanillaRegistry.key();
            }
        };
    }
}
