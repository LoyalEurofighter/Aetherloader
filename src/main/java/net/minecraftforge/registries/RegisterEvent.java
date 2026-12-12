package net.minecraftforge.registries;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.eventbus.api.Event;

import java.util.function.Consumer;
import java.util.function.Supplier;

public class RegisterEvent extends Event {

    @FunctionalInterface
    public interface RegisterHelper<T> {
        void register(ResourceLocation name, T value);

        default void register(String name, T value) {
            register(ResourceLocation.parse(name), value);
        }
    }

    private final ResourceKey<? extends Registry<?>> registryKey;

    public RegisterEvent(ResourceKey<? extends Registry<?>> registryKey) {
        this.registryKey = registryKey;
    }

    public ResourceKey<? extends Registry<?>> getRegistryKey() {
        return registryKey;
    }

    @SuppressWarnings("unchecked")
    public <T> IForgeRegistry<T> getForgeRegistry() {
        return (IForgeRegistry<T>) ForgeRegistries.getRegistry((ResourceKey) registryKey);
    }

    @SuppressWarnings("unchecked")
    public <T> Registry<T> getVanillaRegistry() {
        return (Registry<T>) BuiltInRegistries.byLocation(registryKey.location());
    }

    @SuppressWarnings("unchecked")
    public <T> void register(ResourceKey<? extends Registry<T>> targetRegistry, Consumer<RegisterHelper<T>> consumer) {
        if (!this.registryKey.equals(targetRegistry)) {
            return;
        }
        IForgeRegistry<T> forgeRegistry = ForgeRegistries.getRegistry(targetRegistry);
        Registry<T> vanillaRegistry = (Registry<T>) BuiltInRegistries.byLocation(targetRegistry.location());
        if (forgeRegistry != null) {
            consumer.accept(forgeRegistry::register);
        } else if (vanillaRegistry != null) {
            consumer.accept((name, value) -> Registry.register(vanillaRegistry, name, value));
        }
    }

    public <T> void register(ResourceKey<? extends Registry<T>> targetRegistry, ResourceLocation name, Supplier<T> supplier) {
        register(targetRegistry, helper -> helper.register(name, supplier.get()));
    }
}
